#ifndef __OCR_CRNNNET_H__
#define __OCR_CRNNNET_H__

#include <functional>
#include <mutex>
#include <vector>
#include "OcrStruct.h"
#include "onnxruntime/core/session/onnxruntime_cxx_api.h"
#include <opencv2/core.hpp>
#include <opencv2/imgproc.hpp>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>

class CrnnNet {
public:

    CrnnNet();

    ~CrnnNet();

    void setNumThread(int numOfThread);

    void initModel(AAssetManager *mgr, const std::string &name, const std::string &keysName);

    using RetryCrop = std::function<cv::Mat(size_t, const TextLine &)>;
    std::vector<TextLine> getTextLines(const std::vector<cv::Mat> &images,
                                       const RetryCrop &retry, std::vector<TextLine> &alternates,
                                       int workerLimit = 0);

    int getNumThread() const { return numThread; }

    bool isXnnpackEnabled() const { return xnnpackEnabled; }

private:
    Ort::Session *session = nullptr;
    std::mutex poolMutex;
    Ort::Env ortEnv = Ort::Env(ORT_LOGGING_LEVEL_ERROR, "CrnnNet");
    Ort::SessionOptions sessionOptions = Ort::SessionOptions();
    int numThread = 0;
    bool xnnpackEnabled = false;

    std::vector<Ort::AllocatedStringPtr> inputNamesPtr;
    std::vector<Ort::AllocatedStringPtr> outputNamesPtr;
    std::vector<const char *> inputNames;
    std::vector<const char *> outputNames;

    const float meanValues[3] = {127.5, 127.5, 127.5};
    const float normValues[3] = {1.0 / 127.5, 1.0 / 127.5, 1.0 / 127.5};
    const int dstHeight = 48;

    std::vector<std::string> keys;

    TextLine scoreToTextLine(const float *outputData, size_t dataSize, int h, int w) const;

    TextLine getTextLine(const cv::Mat &src, Ort::Session *sess, cv::Mat &srcResize,
                         std::vector<float> &inputTensorValues) const;
};


#endif //__OCR_CRNNNET_H__
