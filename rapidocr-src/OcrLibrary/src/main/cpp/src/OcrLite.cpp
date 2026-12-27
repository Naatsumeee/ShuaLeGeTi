#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include "OcrLite.h"
#include "OcrUtils.h"

OcrLite::OcrLite() {}

OcrLite::~OcrLite() {}

void OcrLite::init(JNIEnv *jniEnv, jobject assetManager, int numThread, std::string detName,
                   std::string clsName, std::string recName, std::string keysName,
                   int recWorkers) {
    AAssetManager *mgr = AAssetManager_fromJava(jniEnv, assetManager);
    if (mgr == NULL) {
        LOGE(" %s", "AAssetManager==NULL");
    }

    int actualRecWorkers = recWorkers > 0 ? recWorkers : numThread;

    Logger("--- Init DbNet ---\n");
    dbNet.setNumThread(numThread);
    dbNet.initModel(mgr, detName);

    Logger("--- Init AngleNet ---\n");
    angleNet.setNumThread(numThread);
    angleNet.initModel(mgr, clsName);

    Logger("--- Init CrnnNet ---\n");
    crnnNet.setNumThread(actualRecWorkers);
    crnnNet.initModel(mgr, recName, keysName);

    LOGI("初始化完成! dbT=%d recW=%d xnn=(db:%d,cls:%d,rec:%d)",
         dbNet.getNumThread(), crnnNet.getNumThread(),
         dbNet.isXnnpackEnabled() ? 1 : 0,
         angleNet.isXnnpackEnabled() ? 1 : 0,
         crnnNet.isXnnpackEnabled() ? 1 : 0);
}

/*void OcrLite::initLogger(bool isDebug) {
    isLOG = isDebug;
}

void OcrLite::Logger(const char *format, ...) {
    if (!isLOG) return;
    char *buffer = (char *) malloc(8192);
    va_list args;
    va_start(args, format);
    vsprintf(buffer, format, args);
    va_end(args);
    if (isLOG) LOGI("%s", buffer);
    free(buffer);
}*/

std::vector<cv::Mat> getPartImages(cv::Mat &src, std::vector<TextBox> &textBoxes) {
    std::vector<cv::Mat> partImages;
    partImages.reserve(textBoxes.size());
    for (int i = 0; i < textBoxes.size(); ++i) {
        cv::Mat partImg = getRotateCropImage(src, textBoxes[i].boxPoint);
        partImages.emplace_back(std::move(partImg));
    }
    return partImages;
}

OcrResult OcrLite::detect(cv::Mat &src, cv::Rect &originRect, ScaleParam &scale,
                          float boxScoreThresh, float boxThresh,
                          float unClipRatio, bool doAngle, bool mostAngle,
                          bool drawBoxImg) {

    cv::Mat textBoxPaddingImg;
    int thickness = 0;
    if (drawBoxImg) {
        textBoxPaddingImg = src.clone();
        thickness = getThickness(src);
    }

    Logger("=====Start detect=====");
    Logger("ScaleParam(sw:%d,sh:%d,dw:%d,dh:%d,%f,%f)", scale.srcWidth, scale.srcHeight,
           scale.dstWidth, scale.dstHeight,
           scale.ratioWidth, scale.ratioHeight);

    Logger("---------- step: dbNet getTextBoxes ----------");
    double startTime = getCurrentTime();
    std::vector<TextBox> textBoxes = dbNet.getTextBoxes(src, scale, boxScoreThresh, boxThresh, unClipRatio);
    Logger("TextBoxesSize(%ld)", textBoxes.size());
    double endDbNetTime = getCurrentTime();
    double dbNetTime = endDbNetTime - startTime;
    Logger("dbNetTime(%fms)", dbNetTime);

    for (int i = 0; i < textBoxes.size(); ++i) {
        Logger("TextBox[%d][score(%f),[x: %d, y: %d], [x: %d, y: %d], [x: %d, y: %d], [x: %d, y: %d]]",
               i,
               textBoxes[i].score,
               textBoxes[i].boxPoint[0].x, textBoxes[i].boxPoint[0].y,
               textBoxes[i].boxPoint[1].x, textBoxes[i].boxPoint[1].y,
               textBoxes[i].boxPoint[2].x, textBoxes[i].boxPoint[2].y,
               textBoxes[i].boxPoint[3].x, textBoxes[i].boxPoint[3].y);
    }

    if (drawBoxImg) {
        Logger("---------- step: drawTextBoxes ----------");
        drawTextBoxes(textBoxPaddingImg, textBoxes, thickness);
    }

    //---------- getPartImages ----------
    double startCropTime = getCurrentTime();
    std::vector<cv::Mat> partImages = getPartImages(src, textBoxes);
    double cropTime = getCurrentTime() - startCropTime;

    Logger("---------- step: angleNet getAngles ----------");
    double startAngleTime = getCurrentTime();
    std::vector<Angle> angles;
    angles = angleNet.getAngles(partImages, doAngle, mostAngle);
    double angleTime = getCurrentTime() - startAngleTime;

    //Log Angles
    for (int i = 0; i < angles.size(); ++i) {
        Logger("angle[%d][index(%d), score(%f), time(%fms)]", i, angles[i].index, angles[i].score, angles[i].time);
    }

    //Rotate partImgs
    for (int i = 0; i < partImages.size(); ++i) {
        if (!partImages[i].empty() && angles[i].index == 1) {
            partImages.at(i) = matRotateClockWise180(partImages[i]);
        }
    }

    Logger("---------- step: crnnNet getTextLine ----------");
    double startCrnnTime = getCurrentTime();
    std::vector<TextLine> textLines = crnnNet.getTextLines(partImages);
    // Whitespace around long lines shrinks glyphs when normalized to 48px.
    // Re-read only CJK runs, without running detection or orientation a second time.
    std::vector<cv::Mat> crops;
    std::vector<size_t> indices;
    for (size_t i = 0; i < textLines.size(); ++i) {
        if (textBoxes[i].tight.size() != 4 || partImages[i].cols < 3 * partImages[i].rows) continue;
        int han = 0;
        for (unsigned char c : textLines[i].text) if (c >= 0xe4 && c <= 0xe9) ++han;
        if (han < 3) continue;
        auto crop = getRotateCropImage(src, textBoxes[i].tight);
        if (crop.empty() || crop.rows < 8 || crop.cols > 80 * crop.rows) continue;
        if (angles[i].index == 1) crop = matRotateClockWise180(crop);
        indices.push_back(i);
        crops.emplace_back(std::move(crop));
    }
    auto alternates = crnnNet.getTextLines(crops);
    size_t nextAlternate = 0;
    double crnnTime = getCurrentTime() - startCrnnTime;
    if (__ENABLE_CONSOLE__) {
        //Log TextLines
        for (int i = 0; i < textLines.size(); ++i) {
            Logger("textLine[%d](%s)", i, textLines[i].text.c_str());
            std::ostringstream txtScores;
            for (int s = 0; s < textLines[i].charScores.size(); ++s) {
                if (s == 0) {
                    txtScores << textLines[i].charScores[s];
                } else {
                    txtScores << " ," << textLines[i].charScores[s];
                }
            }
            Logger("textScores[%d]{%s}", i, std::string(txtScores.str()).c_str());
            Logger("crnnTime[%d](%fms)", i, textLines[i].time);
        }
    }

    std::vector<TextBlock> textBlocks;
    textBlocks.reserve(textLines.size());
    for (int i = 0; i < textLines.size(); ++i) {
        std::vector<cv::Point> boxPoint = std::vector<cv::Point>(4);
        int padding = originRect.x;//padding conversion
        boxPoint[0] = cv::Point(textBoxes[i].boxPoint[0].x - padding, textBoxes[i].boxPoint[0].y - padding);
        boxPoint[1] = cv::Point(textBoxes[i].boxPoint[1].x - padding, textBoxes[i].boxPoint[1].y - padding);
        boxPoint[2] = cv::Point(textBoxes[i].boxPoint[2].x - padding, textBoxes[i].boxPoint[2].y - padding);
        boxPoint[3] = cv::Point(textBoxes[i].boxPoint[3].x - padding, textBoxes[i].boxPoint[3].y - padding);
        TextBlock textBlock{std::move(boxPoint), textBoxes[i].score, angles[i].index, angles[i].score,
                            angles[i].time, std::move(textLines[i].text), std::move(textLines[i].charScores), textLines[i].time,
                            angles[i].time + textLines[i].time};
        if (nextAlternate < indices.size() && indices[nextAlternate] == i) {
            textBlock.alternate = std::move(alternates[nextAlternate++]);
        }
        textBlocks.emplace_back(std::move(textBlock));
    }

    double endTime = getCurrentTime();
    double fullTime = endTime - startTime;
    LOGI("OcrTiming: db=%.0fms crop=%.0fms angle=%.0fms crnn=%.0fms total=%.0fms boxes=%zu dbT=%d recW=%d xnn=(db:%d,rec:%d)",
         dbNetTime, cropTime, angleTime, crnnTime, fullTime, textBlocks.size(),
         dbNet.getNumThread(), crnnNet.getNumThread(),
         dbNet.isXnnpackEnabled() ? 1 : 0,
         crnnNet.isXnnpackEnabled() ? 1 : 0);
    Logger("=====End detect=====");
    Logger("FullDetectTime(%fms)", fullTime);

    //cropped to original size
    cv::Mat textBoxImg;
    if (drawBoxImg) {
        if (originRect.x > 0 && originRect.y > 0) {
            textBoxPaddingImg(originRect).copyTo(textBoxImg);
        } else {
            textBoxImg = textBoxPaddingImg;
        }
    }

    std::string strRes;
    for (int i = 0; i < textBlocks.size(); ++i) {
        strRes.append(textBlocks[i].text);
        strRes.append("\n");
    }

    return OcrResult{dbNetTime, std::move(textBlocks), textBoxImg, fullTime, std::move(strRes)};
}
