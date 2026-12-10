#include "AngleNet.h"
#include "OcrUtils.h"
#include <atomic>
#include <numeric>
#include <thread>

AngleNet::AngleNet() {}

AngleNet::~AngleNet() {
    delete session;
    session = nullptr;
    inputNamesPtr.clear();
    outputNamesPtr.clear();
}

void AngleNet::setNumThread(int numOfThread) {
    numThread = (std::max)(1, numOfThread);
    sessionOptions.SetIntraOpNumThreads(1);
    sessionOptions.SetInterOpNumThreads(1);
    sessionOptions.SetExecutionMode(ExecutionMode::ORT_SEQUENTIAL);
    sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_EXTENDED);
}

void AngleNet::initModel(AAssetManager *mgr, const std::string &name) {
    int dbModelDataLength = 0;
    void *dbModelData = getModelDataFromAssets(mgr, name.c_str(), dbModelDataLength);
    // 同一进程里这些网络也可能被重复 init（每 new 一次 OcrEngine 都会走），
    // 先释放旧 session，否则每导入一次就多泄漏一组 ONNX 会话。
    if (session != nullptr) {
        delete session;
        session = nullptr;
    }
    session = new Ort::Session(ortEnv, dbModelData, dbModelDataLength,
                               sessionOptions);
    free(dbModelData);
    inputNamesPtr = getInputNames(session);
    outputNamesPtr = getOutputNames(session);
    inputNames.clear();
    for (auto &n : inputNamesPtr) inputNames.push_back(n.get());
    outputNames.clear();
    for (auto &n : outputNamesPtr) outputNames.push_back(n.get());
}

Angle scoreToAngle(const std::vector<float> &outputData) {
    int maxIndex = 0;
    float maxScore = 0;
    for (int i = 0; i < outputData.size(); i++) {
        if (outputData[i] > maxScore) {
            maxScore = outputData[i];
            maxIndex = i;
        }
    }
    return {maxIndex, maxScore};
}

Angle AngleNet::getAngle(const cv::Mat &src) const {
    if (src.empty() || src.rows <= 0 || src.cols <= 0) {
        return {-1, 0.f};
    }
    cv::Mat srcCopy = src;
    std::vector<float> inputTensorValues = substractMeanNormalize(srcCopy, meanValues, normValues);

    std::array<int64_t, 4> inputShape{1, srcCopy.channels(), srcCopy.rows, srcCopy.cols};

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

    int64_t outputCount = std::accumulate(outputShape.begin(), outputShape.end(), 1,
                                          std::multiplies<int64_t>());

    float *floatArray = outputTensor.front().GetTensorMutableData<float>();
    std::vector<float> outputData(floatArray, floatArray + outputCount);
    return scoreToAngle(outputData);
}

std::vector<Angle> AngleNet::getAngles(std::vector<cv::Mat> &partImgs,
                                       bool doAngle, bool mostAngle) {
    int size = static_cast<int>(partImgs.size());
    std::vector<Angle> angles(size);
    if (doAngle) {
        if (numThread <= 1 || size <= 1) {
            for (int i = 0; i < size; ++i) {
                double startAngle = getCurrentTime();
                auto angleImg = adjustTargetImg(partImgs[i], dstWidth, dstHeight);
                Angle angle = getAngle(angleImg);
                double endAngle = getCurrentTime();
                angle.time = endAngle - startAngle;
                angles[i] = angle;
            }
        } else {
            const int workerCount = (std::min)(numThread, size);
            std::atomic<int> nextIdx{0};
            std::vector<std::thread> workers;
            workers.reserve(workerCount);
            for (int w = 0; w < workerCount; ++w) {
                workers.emplace_back([&]() {
                    while (true) {
                        int i = nextIdx.fetch_add(1, std::memory_order_relaxed);
                        if (i >= size) break;
                        double startAngle = getCurrentTime();
                        auto angleImg = adjustTargetImg(partImgs[i], dstWidth, dstHeight);
                        Angle angle = getAngle(angleImg);
                        double endAngle = getCurrentTime();
                        angle.time = endAngle - startAngle;
                        angles[i] = angle;
                    }
                });
            }
            for (auto &t : workers) t.join();
        }
    } else {
        for (int i = 0; i < size; ++i) {
            angles[i] = Angle{-1, 0.f};
        }
    }
    //Most Possible AngleIndex
    if (doAngle && mostAngle) {
        auto angleIndexes = getAngleIndexes(angles);
        double sum = std::accumulate(angleIndexes.begin(), angleIndexes.end(), 0.0);
        double halfPercent = angles.size() / 2.0f;
        int mostAngleIndex;
        if (sum < halfPercent) {//all angle set to 0
            mostAngleIndex = 0;
        } else {//all angle set to 1
            mostAngleIndex = 1;
        }
        Logger("Set All Angle to mostAngleIndex(%d)", mostAngleIndex);
        for (int i = 0; i < angles.size(); ++i) {
            Angle angle = angles[i];
            angle.index = mostAngleIndex;
            angles.at(i) = angle;
        }
    }

    return angles;
}
