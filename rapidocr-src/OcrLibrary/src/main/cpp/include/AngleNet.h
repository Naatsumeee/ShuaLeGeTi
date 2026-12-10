#ifndef __OCR_ANGLENET_H__
#define __OCR_ANGLENET_H__

#include <mutex>
#include "OcrStruct.h"
#include "onnxruntime/core/session/onnxruntime_cxx_api.h"
#include <opencv2/core.hpp>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>

class AngleNet {
public:
    AngleNet();

    ~AngleNet();

    void setNumThread(int numOfThread);

    bool isXnnpackEnabled() const { return xnnpackEnabled; }

    void initModel(AAssetManager *mgr, const std::string &name);

    std::vector<Angle> getAngles(std::vector<cv::Mat> &partImgs, bool doAngle, bool mostAngle);

private:
    // 必须显式初始化为 nullptr：旧代码留空、构造函数又是空的，if (session != nullptr) delete session; 读到的是随机值，首次 init 就 SIGSEGV（CrnnNet::initModel 崩过）。
    Ort::Session *session = nullptr;
    Ort::Env ortEnv = Ort::Env(ORT_LOGGING_LEVEL_ERROR, "AngleNet");
    Ort::SessionOptions sessionOptions = Ort::SessionOptions();
    int numThread = 0;
    bool xnnpackEnabled = false;
    std::mutex runMutex;

    std::vector<Ort::AllocatedStringPtr> inputNamesPtr;
    std::vector<Ort::AllocatedStringPtr> outputNamesPtr;
    std::vector<const char *> inputNames;
    std::vector<const char *> outputNames;

    const float meanValues[3] = {127.5, 127.5, 127.5};
    const float normValues[3] = {1.0 / 127.5, 1.0 / 127.5, 1.0 / 127.5};
    const int dstWidth = 192;
    const int dstHeight = 48;

    Angle getAngle(const cv::Mat &src) const;
};


#endif //__OCR_ANGLENET_H__
