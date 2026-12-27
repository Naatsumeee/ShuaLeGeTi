#include <OcrUtils.h>
#include "OcrResultUtils.h"

OcrResultUtils::OcrResultUtils(JNIEnv *env, OcrResult &ocrResult, jobject boxImg) {
    jniEnv = env;

    jListClass = env->FindClass("java/util/ArrayList");
    jListConstructor = env->GetMethodID(jListClass, "<init>", "()V");
    jListAdd = env->GetMethodID(jListClass, "add", "(Ljava/lang/Object;)Z");

    jPointClass = env->FindClass("com/benjaminwan/ocrlibrary/Point");
    jPointConstructor = env->GetMethodID(jPointClass, "<init>", "(II)V");

    jTextBlockClass = env->FindClass("com/benjaminwan/ocrlibrary/TextBlock");
    jTextBlockConstructor = env->GetMethodID(jTextBlockClass, "<init>",
                                               "(Ljava/util/ArrayList;FIFDLjava/lang/String;[FDDLjava/lang/String;[FZ)V");

    jclass jOcrResultClass = env->FindClass("com/benjaminwan/ocrlibrary/OcrResult");

    if (jOcrResultClass == NULL) {
        LOGE("OcrResult class is null");
    }

    jmethodID jOcrResultConstructor = env->GetMethodID(jOcrResultClass, "<init>",
                                                       "(DLjava/util/ArrayList;Landroid/graphics/Bitmap;DLjava/lang/String;)V");

    jobject textBlocks = getTextBlocks(ocrResult.textBlocks);
    jdouble dbNetTime = (jdouble) ocrResult.dbNetTime;
    jdouble detectTime = (jdouble) ocrResult.detectTime;
    jstring jStrRest = newJStringUtf8(jniEnv, ocrResult.strRes);

    jOcrResult = env->NewObject(jOcrResultClass, jOcrResultConstructor, dbNetTime,
                                textBlocks, boxImg, detectTime, jStrRest);
    env->DeleteLocalRef(textBlocks);
    env->DeleteLocalRef(jStrRest);
    env->DeleteLocalRef(jOcrResultClass);
}

OcrResultUtils::~OcrResultUtils() {
    if (jniEnv != NULL) {
        if (jListClass != nullptr) jniEnv->DeleteLocalRef(jListClass);
        if (jPointClass != nullptr) jniEnv->DeleteLocalRef(jPointClass);
        if (jTextBlockClass != nullptr) jniEnv->DeleteLocalRef(jTextBlockClass);
    }
    jniEnv = NULL;
}

jobject OcrResultUtils::getJObject() {
    return jOcrResult;
}

jobject OcrResultUtils::newJPoint(cv::Point &point) {
    return jniEnv->NewObject(jPointClass, jPointConstructor, point.x, point.y);
}

jobject OcrResultUtils::newJBoxPoint(std::vector<cv::Point> &boxPoint) {
    jobject jList = jniEnv->NewObject(jListClass, jListConstructor);
    for (auto &point : boxPoint) {
        jobject jPoint = newJPoint(point);
        jniEnv->CallBooleanMethod(jList, jListAdd, jPoint);
        jniEnv->DeleteLocalRef(jPoint);
    }
    return jList;
}

jobject OcrResultUtils::getTextBlock(TextBlock &textBlock) {
    jobject jBoxPint = newJBoxPoint(textBlock.boxPoint);
    jfloat jBoxScore = (jfloat) textBlock.boxScore;
    jfloat jAngleScore = (jfloat) textBlock.angleScore;
    jdouble jAngleTime = (jdouble) textBlock.angleTime;
    jstring jText = newJStringUtf8(jniEnv, textBlock.text);
    jfloatArray jCharScores = newJScoreArray(textBlock.charScores);
    jstring alternate = newJStringUtf8(jniEnv, textBlock.alternate.text);
    jfloatArray alternateScores = newJScoreArray(textBlock.alternate.charScores);
    jdouble jCrnnTime = (jdouble) textBlock.crnnTime;
    jdouble jBlockTime = (jdouble) textBlock.blockTime;
    jobject obj = jniEnv->NewObject(jTextBlockClass, jTextBlockConstructor, jBoxPint, jBoxScore,
                                    textBlock.angleIndex, jAngleScore, jAngleTime, jText,
                                    jCharScores, jCrnnTime, jBlockTime, alternate, alternateScores, static_cast<jboolean>(textBlock.gap));
    jniEnv->DeleteLocalRef(alternate);
    jniEnv->DeleteLocalRef(alternateScores);
    jniEnv->DeleteLocalRef(jBoxPint);
    jniEnv->DeleteLocalRef(jText);
    jniEnv->DeleteLocalRef(jCharScores);
    return obj;
}

jobject OcrResultUtils::getTextBlocks(std::vector<TextBlock> &textBlocks) {
    jobject jList = jniEnv->NewObject(jListClass, jListConstructor);
    for (size_t i = 0; i < textBlocks.size(); ++i) {
        jobject jTextBlock = getTextBlock(textBlocks[i]);
        jniEnv->CallBooleanMethod(jList, jListAdd, jTextBlock);
        jniEnv->DeleteLocalRef(jTextBlock);
    }
    return jList;
}

jfloatArray OcrResultUtils::newJScoreArray(std::vector<float> &scores) {
    jfloatArray jScores = jniEnv->NewFloatArray((jsize) scores.size());
    if (!scores.empty()) {
        jniEnv->SetFloatArrayRegion(jScores, 0, (jsize) scores.size(), (jfloat *) scores.data());
    }
    return jScores;
}