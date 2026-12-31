#ifndef __OCR_LITE_H__
#define __OCR_LITE_H__

#include "opencv2/core.hpp"
#include "onnxruntime/core/session/onnxruntime_cxx_api.h"
#include "OcrStruct.h"
#include "DbNet.h"
#include <mutex>
#include "AngleNet.h"
#include "CrnnNet.h"

class OcrLite {
public:
    OcrLite();

    ~OcrLite();

    void init(JNIEnv *jniEnv, jobject assetManager, int numOfThread, std::string detName,
              std::string clsName, std::string recName, std::string keysName,
              int recWorkers = -1);

    // The Java AssetManager must outlive the native pointer used for lazy loading.
    void releaseAssets(JNIEnv *env);
    bool prepareAngle(JNIEnv *env);

    //void initLogger(bool isDebug);

    //void Logger(const char *format, ...);

    OcrResult readLine(cv::Mat &rgb);

    OcrResult detect(cv::Mat &src, cv::Rect &originRect, ScaleParam &scale,
                     float boxScoreThresh, float boxThresh,
                     float unClipRatio, bool doAngle, bool mostAngle,
                     bool drawBoxImg = true, int recLimit = 0, int reviewPolicy = 0);

private:
    bool isLOG = true;
    DbNet dbNet;
    AngleNet angleNet;
    std::once_flag angleOnce;
    jobject assets = nullptr;
    AAssetManager *manager = nullptr;
    std::string angleName;
    int angleThreads = 1;
    CrnnNet crnnNet;
};


#endif