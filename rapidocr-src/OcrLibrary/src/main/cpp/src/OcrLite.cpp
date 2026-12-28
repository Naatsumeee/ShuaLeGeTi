#include <stdexcept>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include "OcrLite.h"
#include "OcrUtils.h"

OcrLite::OcrLite() {}

OcrLite::~OcrLite() {}

bool OcrLite::prepareAngle(JNIEnv *env) {
    try {
        std::call_once(angleOnce, [this]() {
            if (!manager || !assets) throw std::runtime_error("AngleNet assets unavailable");
            angleNet.setNumThread(angleThreads);
            angleNet.initModel(manager, angleName);
        });
        return true;
    } catch (const std::exception &) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "AngleNet load failed");
        return false;
    }
}

void OcrLite::releaseAssets(JNIEnv *env) {
    if (assets) env->DeleteGlobalRef(assets);
    assets = nullptr;
}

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

    // Upright PDF pages and readLine do not need an orientation classifier.
    angleName = clsName;
    angleThreads = numThread;

    Logger("--- Init CrnnNet ---\n");
    crnnNet.setNumThread(actualRecWorkers);
    crnnNet.initModel(mgr, recName, keysName);

    assets = jniEnv->NewGlobalRef(assetManager);
    manager = mgr;
    LOGI("OCR initialized dbT=%d recW=%d (lazy angle)", dbNet.getNumThread(), crnnNet.getNumThread());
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

namespace {
// Estimate the height of ink, not the whitespace added by DB unclip.
// Skip dark, sparse or noisy crops and leave them on the original two-read path.
int inkHeight(const cv::Mat &img, int *inkWidth = nullptr) {
    if (img.empty() || img.type() != CV_8UC3 || img.cols < 3*img.rows || img.rows < 16) return 0;
    int top = img.rows, bottom = -1, left = img.cols, right = -1;
    for (int y = 0; y < img.rows; ++y) {
        const auto *row = img.ptr<unsigned char>(y);
        int dark = 0;
        for (int x = 0; x < img.cols; x += 2) {
            if (row[3*x+1] >= 170) continue;
            ++dark;
            if (inkWidth) {
                left = std::min(left, x);
                right = std::max(right, x);
            }
        }
        if (dark > img.cols/3) return 0;
        if (dark > img.cols/50) {
            top = std::min(top,y);
            bottom = y;
        }
    }
    if (top < 2 || bottom >= img.rows-2 || bottom-top < 10) return 0;
    if (inkWidth) *inkWidth = right-left+1;
    return bottom-top+1;
}

// Short printed choices: keep the wide crop if the visible width already
// accounts for every glyph. Never shortcut numeric, Latin or formula content.
bool completeChoice(const TextLine &line, const cv::Mat &image, int han) {
    if (!line.regularSpacing || han < 3 || han > 5 ||
        line.text.size() != 2 + 3*han || line.charScores.size() != 2 + han ||
        line.text[0] < 'A' || line.text[0] > 'H' || line.text[1] != '.') return false;
    for (size_t i=0; i<line.charScores.size(); ++i) {
        if (line.charScores[i] < (i==1 ? .8f : .98f)) return false;
    }
    int width = 0;
    const int height = inkHeight(image, &width);
    if (height == 0) return false;
    const float pitch = width / (height*(han+1.5f));
    return pitch >= .96f && pitch <= 1.14f;
}

// Accept a single read only when ink geometry and the distribution of CTC
// peaks both support it. Full-width CJK glyphs occupy about twice a digit.
bool completeLine(const TextLine &line, int width, int height) {
    if (!line.regularSpacing || height <= 0 || line.charScores.size() < 8) return false;
    // A comma misread as a question-number separator breaks parsing. Let
    // the wide crop arbitrate ambiguous prefixes and missing punctuation.
    const auto prefix = line.text.find_first_not_of("0123456789");
    if (prefix > 0 && (prefix > 4 ||
        (line.text[prefix] != '.' && line.text.compare(prefix, 3, "．") != 0 &&
         line.text.compare(prefix, 3, "、") != 0))) return false;
    int han=0, units=0;
    float total=0;
    size_t j=0;
    for (size_t pos=0; pos<line.text.size(); ++pos) {
        const auto c = static_cast<unsigned char>(line.text[pos]);
        if ((c & 0xc0) == 0x80) continue;
        if (j >= line.charScores.size()) return false;
        const float score=line.charScores[j++];
        total+=score;
        if (c >= 0xe4 && c <= 0xe9) {
            if (score < .82f) return false;
            ++han;
            units+=2;
        } else if (c >= '0' && c <= '9') {
            if (score < .95f) return false;
            ++units;
        } else if (c=='.' || c==',' || c=='?' || c==':' ||
                   (c==0xef && (line.text.compare(pos,3,"，")==0 || line.text.compare(pos,3,"？")==0 ||
                                line.text.compare(pos,3,"．")==0 || line.text.compare(pos,3,"：")==0)) ||
                   (c==0xe3 && (line.text.compare(pos,3,"、")==0 || line.text.compare(pos,3,"。")==0))) {
            if (score < .55f) return false;
            units+=c<128 ? 1 : 2;
        } else return false; // Latin, formulas, spaces and unusual glyphs
    }
    const float ratio=2.f*width/(std::max(1,units)*height);
    return j==line.charScores.size() && han>=5 && total>=.94f*j && ratio>=.94f && ratio<=1.16f;
}
}

OcrResult OcrLite::readLine(cv::Mat &rgb) {
    OcrResult result{};
    cv::Mat gray;
    cv::cvtColor(rgb, gray, cv::COLOR_BGR2GRAY);
    double lo, hi;
    cv::minMaxLoc(gray, &lo, &hi);
    if (hi-lo < 18) return result;
    const double gain = std::min(3.0, 255.0/(hi-lo));
    gray.convertTo(gray, CV_8U, gain, -lo*gain);
    cv::Mat blur;
    cv::GaussianBlur(gray, blur, cv::Size(3,3), 0.9);
    cv::addWeighted(gray, 1.7, blur, -0.7, 0.0, gray);

    // Keep the horizontal margins. Trim only white rows so the 48px input
    // retains small glyphs. Bound the width of the resulting recognition tensor.
    int top = gray.rows, bottom = -1;
    for (int y=0; y<gray.rows; ++y) {
        const auto *row = gray.ptr<unsigned char>(y);
        int ink=0;
        for (int x=0; x<gray.cols; ++x) ink += row[x] < 175;
        if (ink > gray.cols/60) {
            top = std::min(top, y);
            bottom = y;
        }
    }
    const int h=bottom-top+1;
    if (h<8 || gray.cols > h*48) return result;
    cv::Mat crop;
    cv::cvtColor(gray.rowRange(top, bottom+1), crop, cv::COLOR_GRAY2BGR);
    std::vector<TextLine> unused;
    auto lines = crnnNet.getTextLines({crop}, [](size_t, const TextLine &) {
        return cv::Mat{};
    }, unused);
    TextBlock block{};
    block.text = std::move(lines[0].text);
    block.charScores = std::move(lines[0].charScores);
    result.textBlocks.emplace_back(std::move(block));
    return result;
}

OcrResult OcrLite::detect(cv::Mat &src, cv::Rect &originRect, ScaleParam &scale,
                          float boxScoreThresh, float boxThresh,
                          float unClipRatio, bool doAngle, bool mostAngle,
                          bool drawBoxImg, int recLimit) {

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
    Logger("TextBoxesSize(%zu)", textBoxes.size());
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
    std::vector<cv::Mat> firstPass = partImages;
    std::vector<int> heights(partImages.size());
    size_t accepted=0, rechecked=0;
    std::vector<unsigned char> skipped(partImages.size());
    if (!doAngle) {
        for (size_t i=0; i<partImages.size(); ++i) {
            if (textBoxes[i].tight.size()!=4) continue;
            const int h=inkHeight(partImages[i]);
            if (!h) continue;
            auto tight=getRotateCropImage(src,textBoxes[i].tight);
            if (tight.rows < h-2 || tight.rows > h*1.25f || tight.cols > 80*tight.rows ||
                tight.cols < 7*tight.rows) continue;
            firstPass[i]=std::move(tight);
            heights[i]=h;
        }
    }
    std::vector<TextLine> alternates;
    auto retry = [&](size_t i, const TextLine &line) -> cv::Mat {
        if (heights[i]) {
            if (completeLine(line, firstPass[i].cols, heights[i])) {
                skipped[i] = 1;
                return {};
            }
            return partImages[i];
        }
        const auto &box = textBoxes[i];
        if (box.tight.size() != 4 || partImages[i].cols < 3 * partImages[i].rows) return {};
        int han = 0;
        for (unsigned char c : line.text) if (c >= 0xe4 && c <= 0xe9) ++han;
        if (han < 3) return {};
        if (!doAngle && completeChoice(line, partImages[i], han)) {
            skipped[i] = 1;
            return {};
        }
        auto crop = getRotateCropImage(src, box.tight);
        if (crop.empty() || crop.rows < 8 || crop.cols > 80 * crop.rows) return {};
        if (angles[i].index == 1) crop = matRotateClockWise180(crop);
        return crop;
    };
    auto textLines = crnnNet.getTextLines(firstPass, retry, alternates, recLimit);
    for (size_t i=0; i<textLines.size(); ++i) {
        if (!alternates[i].text.empty()) {
            ++rechecked;
            // Kotlin reconciliation expects the wide read first.
            if (heights[i]) std::swap(textLines[i], alternates[i]);
        } else if (skipped[i]) ++accepted;
    }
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
        textBlock.gap = !textLines[i].regularSpacing &&
                        (alternates[i].text.empty() || !alternates[i].regularSpacing);
        textBlock.alternate = std::move(alternates[i]);
        textBlocks.emplace_back(std::move(textBlock));
    }

    double endTime = getCurrentTime();
    double fullTime = endTime - startTime;
    LOGI("OcrTiming: db=%.0fms crop=%.0fms angle=%.0fms crnn=%.0fms total=%.0fms boxes=%zu accepted=%zu recheck=%zu dbT=%d recW=%d xnn=(db:%d,rec:%d)",
         dbNetTime, cropTime, angleTime, crnnTime, fullTime, textBlocks.size(), accepted, rechecked,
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
