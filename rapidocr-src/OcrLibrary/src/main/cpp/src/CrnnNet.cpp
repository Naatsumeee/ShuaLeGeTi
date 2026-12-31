#include "CrnnNet.h"
#include "OcrUtils.h"
#include <algorithm>
#include <atomic>
#include <numeric>
#include <thread>

CrnnNet::CrnnNet() {}

CrnnNet::~CrnnNet() {
    delete session;
    session = nullptr;
    inputNamesPtr.clear();
    outputNamesPtr.clear();
}

void CrnnNet::setNumThread(int numOfThread) {
    numThread = (std::max)(1, numOfThread);
    // 48x320 小裁片上每层做多线程同步反而拖慢；Session 设为单线程 CPU EP，
    // 由 getTextLines 用 std::thread 池共享同一个 Session 并行识别多行（省 ~400MB 内存且实测最快）。
    sessionOptions = Ort::SessionOptions();
    // Variable line widths do not have a stable allocation pattern.
    sessionOptions.DisableMemPattern();
    sessionOptions.SetIntraOpNumThreads(1);
    sessionOptions.SetInterOpNumThreads(1);
    sessionOptions.SetExecutionMode(ExecutionMode::ORT_SEQUENTIAL);
    sessionOptions.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_EXTENDED);
    xnnpackEnabled = false;
}

char *readKeysFromAssets(AAssetManager *mgr, const std::string &keysName) {
    //LOGI("readKeysFromAssets start...");
    if (mgr == NULL) {
        LOGE(" %s", "AAssetManager==NULL");
        return NULL;
    }
    char *buffer;
    /*获取文件名并打开*/
    AAsset *asset = AAssetManager_open(mgr, keysName.c_str(), AASSET_MODE_UNKNOWN);
    if (asset == NULL) {
        LOGE(" %s", "asset==NULL");
        return NULL;
    }
    /*获取文件大小*/
    off_t bufferSize = AAsset_getLength(asset);
    //LOGI("file size : %d", bufferSize);
    buffer = (char *) malloc(bufferSize + 1);
    buffer[bufferSize] = 0;
    int numBytesRead = AAsset_read(asset, buffer, bufferSize);
    //LOGI("readKeysFromAssets: %d", numBytesRead);
    /*关闭文件*/
    AAsset_close(asset);
    //LOGI("readKeysFromAssets exit...");
    return buffer;
}

void CrnnNet::initModel(AAssetManager *mgr, const std::string &name, const std::string &keysName) {
    int dbModelDataLength = 0;
    void *dbModelData = getModelDataFromAssets(mgr, name.c_str(), dbModelDataLength);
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

    //load keys
    // 重要：keys 是成员变量，initModel 可能在同一进程里被调用多次（每次新建
    // OcrEngine 都会走一遍）。旧代码只 emplace_back 从不清空，第二次初始化时
    // 字典长度翻倍，keys[maxIndex] 整体错位一个字典项 —— 表现为「同一份文件
    // 偶发成片乱码」。这里必须先清空。
    keys.clear();
    char *buffer = readKeysFromAssets(mgr, keysName);
    if (buffer != NULL) {
        std::istringstream inStr(buffer);
        std::string line;
        while (getline(inStr, line)) {
            // 某些字典文件行尾带 \r（Windows 换行），会多出一个不可见字符，
            // 导致该行之后的索引全部偏移一位。
            if (!line.empty() && line.back() == '\r') {
                line.pop_back();
            }
            if (line.empty()) {
                continue;
            }
            keys.emplace_back(line);
        }
        free(buffer);
    } else {
        LOGE(" txt file not found");
        return;
    }
    keys.insert(keys.begin(),
                "#"); // blank char for ctc
    keys.emplace_back(" ");
    LOGI("keys size(%zu)", keys.size());
}

template<class ForwardIterator>
inline static size_t argmax(ForwardIterator first, ForwardIterator last) {
    return std::distance(first, std::max_element(first, last));
}

TextLine CrnnNet::scoreToTextLine(const float *outputData, size_t dataSize, int h, int w) const {
    auto keySize = keys.size();
    std::string strRes;
    std::vector<float> scores;
    int lastIndex = 0;
    int lastPeak = -1;
    int maxGap = 0;
    int firstPeak = -1;

    for (int i = 0; i < h; i++) {
        size_t start = static_cast<size_t>(i) * static_cast<size_t>(w);
        size_t stop = (std::min)(static_cast<size_t>(i + 1) * static_cast<size_t>(w), dataSize);
        if (start >= stop) break;
        int maxIndex = 0;
        float maxValue = outputData[start];
        const float *row = outputData + start;
        const size_t len = stop - start;
        // PP-OCRv5 outputs softmax probabilities. A majority class is already
        // the unique maximum, especially common for the CTC blank.
        for (size_t c = 1; maxValue <= 0.5f && c < len; ++c) {
            if (row[c] > maxValue) {
                maxValue = row[c];
                maxIndex = static_cast<int>(c);
            }
        }

        if (maxIndex > 0 && static_cast<size_t>(maxIndex) < keySize && (!(i > 0 && maxIndex == lastIndex))) {
            if (lastPeak >= 0) maxGap = std::max(maxGap, i-lastPeak);
            else firstPeak = i;
            lastPeak = i;
            scores.emplace_back(maxValue);
            strRes.append(keys[maxIndex]);
        }
        lastIndex = maxIndex;
    }
    const float pitch = float(h) / std::max<size_t>(scores.size(), 1);
    const bool regular = firstPeak >= 0 && firstPeak <= pitch * 1.6f &&
                         h-1-lastPeak <= pitch * 1.6f && maxGap <= pitch * 1.85f;
    return {std::move(strRes), std::move(scores), 0.0, regular};
}

TextLine CrnnNet::getTextLine(const cv::Mat &src, Ort::Session *sess, cv::Mat &srcResize,
                              std::vector<float> &inputTensorValues) const {
    if (sess == nullptr || src.empty() || src.rows <= 0 || src.cols <= 0) {
        return {"", {}, 0.0};
    }
    float scale = (float) dstHeight / (float) src.rows;
    int dstWidth = (std::max)(1, int((float) src.cols * scale));

    resize(src, srcResize, cv::Size(dstWidth, dstHeight));

    normalizeInto(srcResize, meanValues, normValues, inputTensorValues);

    std::array<int64_t, 4> inputShape{1, srcResize.channels(), srcResize.rows, srcResize.cols};

    auto memoryInfo = Ort::MemoryInfo::CreateCpu(OrtDeviceAllocator, OrtMemTypeCPU);

    Ort::Value inputTensor = Ort::Value::CreateTensor<float>(memoryInfo, inputTensorValues.data(),
                                                             inputTensorValues.size(),
                                                             inputShape.data(),
                                                             inputShape.size());
    assert(inputTensor.IsTensor());
    auto outputTensor = sess->Run(Ort::RunOptions{nullptr}, inputNames.data(), &inputTensor,
                                  inputNames.size(), outputNames.data(), outputNames.size());

    assert(outputTensor.size() == 1 && outputTensor.front().IsTensor());

    std::vector<int64_t> outputShape = outputTensor[0].GetTensorTypeAndShapeInfo().GetShape();

    size_t outputCount = static_cast<size_t>(std::accumulate(outputShape.begin(), outputShape.end(), 1LL,
                                                             std::multiplies<int64_t>()));

    const float *floatArray = outputTensor.front().GetTensorMutableData<float>();
    return scoreToTextLine(floatArray, outputCount, static_cast<int>(outputShape[1]), static_cast<int>(outputShape[2]));
}

std::vector<TextLine> CrnnNet::getTextLines(const std::vector<cv::Mat> &images,
                                            const RetryCrop &retry, std::vector<TextLine> &alternates,
                                            int workerLimit) {
    std::lock_guard<std::mutex> lock(poolMutex);
    const size_t count = images.size();
    std::vector<TextLine> lines(count);
    alternates.resize(count);
    if (!session || !count) return lines;

    // Balance long stems against short choices. Each worker owns both reads of
    // the same index, so a second pool and a page-wide retry barrier are unnecessary.
    std::vector<size_t> order(count);
    std::iota(order.begin(), order.end(), 0);
    auto cost = [&](size_t i) {
        return images[i].cols / float(std::max(1, images[i].rows));
    };
    // Keep the input order on pages with unusually large tensors to avoid
    // scheduling all of their peak allocations together.
    if (std::none_of(order.begin(), order.end(), [&](size_t i) { return cost(i) > 48.f; })) {
        std::stable_sort(order.begin(), order.end(), [&](size_t a, size_t b) {
            return cost(a) > cost(b);
        });
    }
    std::atomic<size_t> cursor{0};
    auto worker = [&]() {
        // Each thread owns its scratch until this page completes, including retries.
        // No tensor view escapes getTextLine or crosses a concurrent Run.
        cv::Mat resized;
        std::vector<float> input;
        for (;;) {
            const auto slot = cursor.fetch_add(1, std::memory_order_relaxed);
            if (slot >= count) break;
            const auto i = order[slot];
            const double start = getCurrentTime();
            lines[i] = getTextLine(images[i], session, resized, input);
            auto extra = retry(i, lines[i]);
            if (!extra.empty()) alternates[i] = getTextLine(extra, session, resized, input);
            lines[i].time = getCurrentTime() - start;
        }
    };
    std::vector<std::thread> workers;
    const int limit = workerLimit > 0 ? std::min(numThread, workerLimit) : numThread;
    const size_t concurrency = std::min<size_t>(limit, count);
    for (size_t w=1; w<concurrency; ++w) workers.emplace_back(worker);
    worker();
    for (auto &thread : workers) thread.join();
    return lines;
}
