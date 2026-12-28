#include "DbNet.h"
#include "OcrUtils.h"
#include <numeric>

DbNet::DbNet() {}

DbNet::~DbNet() {
    delete session;
    session = nullptr;
    inputNamesPtr.clear();
    outputNamesPtr.clear();
}

void DbNet::setNumThread(int numOfThread) {
    numThread = (std::max)(1, numOfThread);
    sessionOptions = Ort::SessionOptions();
    // Full-resolution activations dwarf the model. Do not pin their peak between pages.
    sessionOptions.DisableCpuMemArena();
    // Reuse the allocation plan on successive pages of the same shape.
    sessionOptions.EnableMemPattern();
    sessionOptions.SetIntraOpNumThreads(numThread);
    sessionOptions.SetInterOpNumThreads(1);
    sessionOptions.SetExecutionMode(ExecutionMode::ORT_SEQUENTIAL);
    sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_EXTENDED);
    xnnpackEnabled = false;
}

void DbNet::initModel(AAssetManager *mgr, const std::string &name) {
    int dbModelDataLength = 0;
    void *dbModelData = getModelDataFromAssets(mgr, name.c_str(), dbModelDataLength);
    // 同一进程里这些网络也可能被重复 init（每 new 一次 OcrEngine 都会走），
    // 先释放旧 session，否则每导入一次就多泄漏一组 ONNX 会话。
    if (session != nullptr) {
        delete session;
        session = nullptr;
    }
    session = new Ort::Session(ortEnv, dbModelData, dbModelDataLength, sessionOptions);
    free(dbModelData);
    inputNamesPtr = getInputNames(session);
    outputNamesPtr = getOutputNames(session);
    inputNames.clear();
    for (auto &n : inputNamesPtr) inputNames.push_back(n.get());
    outputNames.clear();
    for (auto &n : outputNamesPtr) outputNames.push_back(n.get());
}

std::vector<TextBox> findRsBoxes(const cv::Mat &predMat, const cv::Mat &dilateMat, ScaleParam &s,
                                 const float boxScoreThresh, const float unClipRatio) {
    const int longSideThresh = 3;//minBox 长边门限
    const int maxCandidates = 1000;

    std::vector<std::vector<cv::Point>> contours;
    std::vector<cv::Vec4i> hierarchy;

    cv::findContours(dilateMat, contours, hierarchy, cv::RETR_LIST,
                     cv::CHAIN_APPROX_SIMPLE);

    int numContours = contours.size() >= maxCandidates ? maxCandidates : contours.size();

    std::vector<TextBox> rsBoxes;

    for (int i = 0; i < numContours; i++) {
        if (contours[i].size() <= 2) {
            continue;
        }
        cv::RotatedRect minAreaRect = cv::minAreaRect(contours[i]);

        float longSide;
        std::vector<cv::Point2f> minBoxes = getMinBoxes(minAreaRect, longSide);

        if (longSide < longSideThresh) {
            continue;
        }

        float boxScore = boxScoreFast(minBoxes, predMat);
        if (boxScore < boxScoreThresh)
            continue;

        //-----unClip-----
        cv::RotatedRect clipRect = unClip(minBoxes, unClipRatio);
        if (clipRect.size.height < 1.001 && clipRect.size.width < 1.001) {
            continue;
        }
        //-----unClip-----

        std::vector<cv::Point2f> clipMinBoxes = getMinBoxes(clipRect, longSide);
        if (longSide < longSideThresh + 2)
            continue;

        std::vector<cv::Point> intClipMinBoxes;

        for (int p = 0; p < clipMinBoxes.size(); p++) {
            float x = clipMinBoxes[p].x / s.ratioWidth;
            float y = clipMinBoxes[p].y / s.ratioHeight;
            int ptX = (std::min)((std::max)(int(x), 0), s.srcWidth - 1);
            int ptY = (std::min)((std::max)(int(y), 0), s.srcHeight - 1);
            cv::Point point{ptX, ptY};
            intClipMinBoxes.push_back(point);
        }
        TextBox box{std::move(intClipMinBoxes), boxScore, {}};
        // Reuse the original contour. Keep the wider box for layout and first-pass recognition.
        if (unClipRatio > 0.8f && clipRect.size.area() > 0) {
            auto inner = unClip(minBoxes, 0.5f);
            if (inner.size.width >= 6 && inner.size.height >= 6) {
                for (const auto &pt : getMinBoxes(inner, longSide)) {
                    box.tight.emplace_back(std::clamp(int(pt.x / s.ratioWidth), 0, s.srcWidth-1),
                                           std::clamp(int(pt.y / s.ratioHeight), 0, s.srcHeight-1));
                }
            }
        }
        rsBoxes.emplace_back(std::move(box));
    }
    reverse(rsBoxes.begin(), rsBoxes.end());
    return rsBoxes;
}

std::vector<TextBox>
DbNet::getTextBoxes(cv::Mat &src, ScaleParam &s, float boxScoreThresh, float boxThresh,
                    float unClipRatio) {
    std::lock_guard<std::mutex> lock(runMutex);
    cv::Mat srcResize;
    resize(src, srcResize, cv::Size(s.dstWidth, s.dstHeight));
    std::vector<float> inputTensorValues = substractMeanNormalize(srcResize, meanValues,
                                                                  normValues);

    std::array<int64_t, 4> inputShape{1, srcResize.channels(), srcResize.rows, srcResize.cols};
    srcResize.release();

    auto memoryInfo = Ort::MemoryInfo::CreateCpu(OrtDeviceAllocator, OrtMemTypeCPU);

    Ort::Value inputTensor = Ort::Value::CreateTensor<float>(memoryInfo, inputTensorValues.data(),
                                                             inputTensorValues.size(),
                                                             inputShape.data(),
                                                             inputShape.size());
    assert(inputTensor.IsTensor());
    auto outputTensor = session->Run(Ort::RunOptions{nullptr}, inputNames.data(), &inputTensor,
                                     inputNames.size(), outputNames.data(), outputNames.size());
    assert(outputTensor.size() == 1 && outputTensor.front().IsTensor());
    std::vector<int64_t> outputShape = outputTensor[0].GetTensorTypeAndShapeInfo().GetShape();
    float *floatArray = outputTensor.front().GetTensorMutableData<float>();

    //-----Data preparation-----
    int outHeight = static_cast<int>(outputShape[2]);
    int outWidth = static_cast<int>(outputShape[3]);
    int area = outHeight * outWidth;

    cv::Mat predMat(outHeight, outWidth, CV_32F, floatArray);
    cv::Mat cBufMat(outHeight, outWidth, CV_8UC1);
    unsigned char *cbufPtr = cBufMat.data;
    for (int i = 0; i < area; i++) {
        float v = floatArray[i] * 255.0f;
        if (v < 0.0f) v = 0.0f;
        else if (v > 255.0f) v = 255.0f;
        cbufPtr[i] = static_cast<unsigned char>(v);
    }

    //-----boxThresh-----
    const double maxValue = 255;
    const double threshold = boxThresh * 255;
    cv::threshold(cBufMat, cBufMat, threshold, maxValue, cv::THRESH_BINARY);

    //-----dilate-----
    cv::Mat dilateMat;
    cv::Mat dilateElement = cv::getStructuringElement(cv::MORPH_RECT, cv::Size(2, 2));
    cv::dilate(cBufMat, dilateMat, dilateElement);

    return findRsBoxes(predMat, dilateMat, s, boxScoreThresh, unClipRatio);
}
