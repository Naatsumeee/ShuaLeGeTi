#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include "BitmapUtils.h"
#include "OcrUtils.h"
#include "opencv2/core.hpp"
#include "opencv2/imgproc.hpp"

using namespace cv;

namespace {

std::vector<Point2f> orderQuad(const std::vector<Point2f> &pts) {
    std::vector<Point2f> out(4);
    float minSum = 1e9f, maxSum = -1e9f;
    float minDiff = 1e9f, maxDiff = -1e9f;
    for (const auto &p : pts) {
        float s = p.x + p.y;
        float d = p.y - p.x;
        if (s < minSum) { minSum = s; out[0] = p; } // TL
        if (s > maxSum) { maxSum = s; out[2] = p; } // BR
        if (d < minDiff) { minDiff = d; out[1] = p; } // TR
        if (d > maxDiff) { maxDiff = d; out[3] = p; } // BL
    }
    return out;
}

void rotateRgba(const Mat &src, Mat &dst, int rotationDeg) {
    int r = ((rotationDeg % 360) + 360) % 360;
    if (r == 90) {
        cv::rotate(src, dst, ROTATE_90_CLOCKWISE);
    } else if (r == 180) {
        cv::rotate(src, dst, ROTATE_180);
    } else if (r == 270) {
        cv::rotate(src, dst, ROTATE_90_COUNTERCLOCKWISE);
    } else {
        dst = src;
    }
}

void estimateBackground(const Mat &src, Mat &bgOut) {
    int smallW = std::max(32, src.cols / 6);
    int smallH = std::max(32, src.rows / 6);
    Mat small;
    cv::resize(src, small, Size(smallW, smallH), 0, 0, INTER_AREA);
    Mat kernel = cv::getStructuringElement(MORPH_ELLIPSE, Size(9, 9));
    Mat dilated;
    cv::dilate(small, dilated, kernel);
    Mat blurred;
    cv::GaussianBlur(dilated, blurred, Size(15, 15), 0);
    cv::resize(blurred, bgOut, src.size(), 0, 0, INTER_LINEAR);
}

void sharpenUnsharp(Mat &img) {
    Mat blur, sharpened;
    cv::GaussianBlur(img, blur, Size(0, 0), 1.2);
    cv::addWeighted(img, 1.22, blur, -0.22, 0.0, sharpened);
    img = sharpened;
}

void enhanceColorWhiteboard(const Mat &rgb, Mat &out) {
    Mat bg;
    estimateBackground(rgb, bg);
    std::vector<Mat> srcCh(3), bgCh(3), outCh(3);
    cv::split(rgb, srcCh);
    cv::split(bg, bgCh);
    for (int c = 0; c < 3; ++c) {
        Mat w32, b32, norm32, norm8;
        srcCh[c].convertTo(w32, CV_32FC1);
        bgCh[c].convertTo(b32, CV_32FC1);
        cv::max(b32, 1.0, b32);
        cv::divide(w32, b32, norm32, 255.0);
        norm32.convertTo(norm8, CV_8UC1);
        norm8.convertTo(outCh[c], CV_8UC1, 1.14, -20.0);
    }
    cv::merge(outCh, out);
    sharpenUnsharp(out);
}

void enhanceBwScan(const Mat &rgb, Mat &outGray) {
    Mat gray;
    cv::cvtColor(rgb, gray, COLOR_RGB2GRAY);
    Mat bg;
    estimateBackground(gray, bg);
    Mat g32, b32, norm32, norm8;
    gray.convertTo(g32, CV_32FC1);
    bg.convertTo(b32, CV_32FC1);
    cv::max(b32, 1.0f, b32);
    cv::divide(g32, b32, norm32, 255.0);
    norm32.convertTo(norm8, CV_8UC1);
    norm8.convertTo(outGray, CV_8UC1, 1.48, -88.0);
    sharpenUnsharp(outGray);
}

bool validateAndScoreQuad(
        const std::vector<Point2f> &rawPts,
        const Mat &blurredGray,
        const Mat &rgb,
        const Mat &edgeMap,
        int imgW,
        int imgH,
        double weight,
        double &bestScore,
        std::vector<Point2f> &bestQuad) {
    if (rawPts.size() != 4 || imgW <= 0 || imgH <= 0) return false;
    std::vector<Point2f> ordered = orderQuad(rawPts);

    std::vector<Point> intQuad(4);
    bool allNearEdge = true;
    for (int i = 0; i < 4; ++i) {
        float nx = ordered[i].x / (float) imgW;
        float ny = ordered[i].y / (float) imgH;
        if (nx > 0.015f && nx < 0.985f && ny > 0.015f && ny < 0.985f) {
            allNearEdge = false;
        }
        intQuad[i] = Point((int) std::round(ordered[i].x), (int) std::round(ordered[i].y));
    }
    if (allNearEdge) return false;
    if (!cv::isContourConvex(intQuad)) return false;

    double area = std::fabs(cv::contourArea(ordered));
    double areaRatio = area / ((double) imgW * (double) imgH);
    if (areaRatio < 0.30 || areaRatio > 0.96) return false;

    auto dist = [](const Point2f &a, const Point2f &b) {
        return std::hypot((double) (a.x - b.x), (double) (a.y - b.y));
    };
    double topW = dist(ordered[0], ordered[1]);
    double rightH = dist(ordered[1], ordered[2]);
    double bottomW = dist(ordered[3], ordered[2]);
    double leftH = dist(ordered[0], ordered[3]);
    double minSide = std::min(std::min(topW, bottomW), std::min(leftH, rightH));
    if (minSide < 0.30 * std::min(imgW, imgH)) return false;

    if (std::min(topW, bottomW) / std::max(topW, bottomW) < 0.55) return false;
    if (std::min(leftH, rightH) / std::max(leftH, rightH) < 0.55) return false;

    double maxAbsCos = 0.0;
    for (int i = 0; i < 4; ++i) {
        const Point2f &prev = ordered[(i + 3) % 4];
        const Point2f &curr = ordered[i];
        const Point2f &next = ordered[(i + 1) % 4];
        double dx1 = prev.x - curr.x, dy1 = prev.y - curr.y;
        double dx2 = next.x - curr.x, dy2 = next.y - curr.y;
        double denom = std::hypot(dx1, dy1) * std::hypot(dx2, dy2);
        if (denom < 1e-3) return false;
        double absCos = std::fabs((dx1 * dx2 + dy1 * dy2) / denom);
        if (absCos > 0.50) return false;
        if (absCos > maxAbsCos) maxAbsCos = absCos;
    }

    // 校验非画面边缘处（内侧边）是否确实存在“纸张 vs 背景”的亮度/色彩/边缘跳变，
    // 防止近拍未包含完整纸张时被光照阴影或文字行腰斩。
    Point2f centroid(0.0f, 0.0f);
    for (const auto &p : ordered) centroid += p;
    centroid *= 0.25f;

    const float borderEpsX = 0.03f * (float) imgW;
    const float borderEpsY = 0.03f * (float) imgH;
    int frameEdgeCount = 0;
    bool isFrameEdge[4] = {false, false, false, false};
    for (int e = 0; e < 4; ++e) {
        const Point2f &p1 = ordered[e];
        const Point2f &p2 = ordered[(e + 1) % 4];
        bool clipped =
                (p1.x <= borderEpsX && p2.x <= borderEpsX) ||
                (p1.x >= imgW - 1 - borderEpsX && p2.x >= imgW - 1 - borderEpsX) ||
                (p1.y <= borderEpsY && p2.y <= borderEpsY) ||
                (p1.y >= imgH - 1 - borderEpsY && p2.y >= imgH - 1 - borderEpsY);
        isFrameEdge[e] = clipped;
        if (clipped) frameEdgeCount++;
    }

    const double step = std::max(6.0, 0.025 * std::min(imgW, imgH));
    for (int e = 0; e < 4; ++e) {
        if (isFrameEdge[e]) continue;
        const Point2f &p1 = ordered[e];
        const Point2f &p2 = ordered[(e + 1) % 4];
        double ex = p2.x - p1.x;
        double ey = p2.y - p1.y;
        double len = std::hypot(ex, ey);
        if (len < 1.0) return false;

        // 法线方向：指向质心的一侧为内侧（纸张），反方向为外侧（背景）
        double nx = -ey / len;
        double ny = ex / len;
        Point2f mid(0.5f * (p1.x + p2.x), 0.5f * (p1.y + p2.y));
        if (nx * (centroid.x - mid.x) + ny * (centroid.y - mid.y) < 0.0) {
            nx = -nx;
            ny = -ny;
        }

        int validSamples = 0;
        int supportCount = 0;
        int edgeHits = 0;
        double sumLumDiff = 0.0;
        double sumColorDiff = 0.0;
        double sumOutGray = 0.0;

        for (int s = 0; s < 12; ++s) {
            double t = 0.15 + (0.70 * s) / 11.0;
            double px = p1.x + ex * t;
            double py = p1.y + ey * t;
            int ix = (int) std::round(px + nx * step);
            int iy = (int) std::round(py + ny * step);
            int ox = (int) std::round(px - nx * step);
            int oy = (int) std::round(py - ny * step);
            if (ix < 0 || ix >= imgW || iy < 0 || iy >= imgH ||
                ox < 0 || ox >= imgW || oy < 0 || oy >= imgH) {
                continue;
            }
            validSamples++;
            double inG = (double) blurredGray.at<uchar>(iy, ix);
            double outG = (double) blurredGray.at<uchar>(oy, ox);
            double lumDiff = inG - outG;
            Vec3b inC = rgb.at<Vec3b>(iy, ix);
            Vec3b outC = rgb.at<Vec3b>(oy, ox);
            double colDiff = std::abs((int) inC[0] - (int) outC[0]) +
                             std::abs((int) inC[1] - (int) outC[1]) +
                             std::abs((int) inC[2] - (int) outC[2]);
            sumLumDiff += lumDiff;
            sumColorDiff += colDiff;
            sumOutGray += outG;
            if (lumDiff >= 14.0 || colDiff >= 42.0) {
                supportCount++;
            }

            if (!edgeMap.empty()) {
                int cx = std::max(1, std::min(imgW - 2, (int) std::round(px)));
                int cy = std::max(1, std::min(imgH - 2, (int) std::round(py)));
                bool hit = false;
                for (int dy = -1; dy <= 1 && !hit; ++dy) {
                    const uchar *er = edgeMap.ptr<uchar>(cy + dy);
                    for (int dx = -1; dx <= 1; ++dx) {
                        if (er[cx + dx] > 0) {
                            hit = true;
                            break;
                        }
                    }
                }
                if (hit) edgeHits++;
            }
        }

        if (validSamples < 4) continue;
        double avgLumDiff = sumLumDiff / validSamples;
        double avgColorDiff = sumColorDiff / validSamples;
        double avgOutGray = sumOutGray / validSamples;
        double supportRatio = (double) supportCount / validSamples;
        double edgeHitRatio = (double) edgeHits / validSamples;

        if (frameEdgeCount >= 2) {
            if (!((avgLumDiff >= 26.0 || avgColorDiff >= 68.0) && supportRatio >= 0.65)) {
                return false;
            }
        } else {
            if (avgOutGray >= 155.0 && std::fabs(avgLumDiff) < 20.0 && avgColorDiff < 42.0) {
                return false;
            }
            if (!(avgLumDiff >= 16.0 || avgColorDiff >= 48.0 || edgeHitRatio >= 0.55)) {
                return false;
            }
        }
    }

    double score = weight * areaRatio * (1.0 - 0.5 * maxAbsCos);
    if (score > bestScore) {
        bestScore = score;
        bestQuad.clear();
        for (const auto &p : ordered) {
            bestQuad.emplace_back(
                    std::max(0.0f, std::min(1.0f, p.x / (float) imgW)),
                    std::max(0.0f, std::min(1.0f, p.y / (float) imgH)));
        }
        return true;
    }
    return false;
}

void extractQuadFromContours(
        const Mat &mask,
        const Mat &blurredGray,
        const Mat &rgb,
        const Mat &edgeMap,
        int imgW,
        int imgH,
        bool allowHullReduction,
        double &bestScore,
        std::vector<Point2f> &bestQuad) {
    const int pad = 2;
    Mat padded;
    cv::copyMakeBorder(mask, padded, pad, pad, pad, pad, BORDER_CONSTANT, Scalar(0));

    std::vector<std::vector<Point>> contours;
    cv::findContours(padded, contours, RETR_EXTERNAL, CHAIN_APPROX_SIMPLE);
    double minArea = 0.26 * imgW * imgH;
    const double epsFactors[] = {0.02, 0.03, 0.04};

    for (const auto &c : contours) {
        double area = cv::contourArea(c);
        if (area < minArea) continue;

        std::vector<Point> hull;
        cv::convexHull(c, hull);
        double hullArea = cv::contourArea(hull);
        if (hullArea < minArea) continue;
        double solidity = area / hullArea;
        if (solidity < 0.80) continue;
        double peri = cv::arcLength(hull, true);
        if (peri < 10.0) continue;

        bool matched4 = false;
        for (double f : epsFactors) {
            std::vector<Point> approx;
            cv::approxPolyDP(hull, approx, f * peri, true);
            if (approx.size() == 4) {
                std::vector<Point2f> pts;
                pts.reserve(4);
                for (const auto &pt : approx) {
                    pts.emplace_back((float) (pt.x - pad), (float) (pt.y - pad));
                }
                if (validateAndScoreQuad(pts, blurredGray, rgb, edgeMap, imgW, imgH, 1.0, bestScore, bestQuad)) {
                    matched4 = true;
                }
                break;
            }
        }

        if (!matched4 && allowHullReduction && solidity >= 0.86 && hullArea >= 0.30 * imgW * imgH) {
            std::vector<Point> poly;
            cv::approxPolyDP(hull, poly, 0.015 * peri, true);
            if (poly.size() >= 5 && poly.size() <= 12) {
                std::vector<Point2f> pts;
                pts.reserve(poly.size());
                for (const auto &pt : poly) {
                    pts.emplace_back((float) (pt.x - pad), (float) (pt.y - pad));
                }
                while (pts.size() > 4) {
                    int dropIdx = 0;
                    double minTri = 1e18;
                    int n = (int) pts.size();
                    for (int i = 0; i < n; ++i) {
                        const Point2f &a = pts[(i + n - 1) % n];
                        const Point2f &b = pts[i];
                        const Point2f &d = pts[(i + 1) % n];
                        double cross = std::fabs((double) (a.x - b.x) * (d.y - b.y) -
                                                 (double) (a.y - b.y) * (d.x - b.x));
                        if (cross < minTri) {
                            minTri = cross;
                            dropIdx = i;
                        }
                    }
                    pts.erase(pts.begin() + dropIdx);
                }
                validateAndScoreQuad(pts, blurredGray, rgb, edgeMap, imgW, imgH, 0.90, bestScore, bestQuad);
            }
        }
    }
}

int computeMedianGray(const Mat &gray) {
    int hist[256] = {0};
    for (int r = 0; r < gray.rows; ++r) {
        const uchar *row = gray.ptr<uchar>(r);
        for (int c = 0; c < gray.cols; ++c) {
            hist[row[c]]++;
        }
    }
    int target = (gray.rows * gray.cols) / 2;
    int acc = 0;
    for (int v = 0; v < 256; ++v) {
        acc += hist[v];
        if (acc >= target) return v;
    }
    return 128;
}

} // namespace

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_benjaminwan_ocrlibrary_DocumentScanner_nativeDetectQuad(
        JNIEnv *env, jobject /*thiz*/, jobject bitmap) {
    Mat rgba;
    bitmapToMat(env, bitmap, rgba);
    if (rgba.empty()) return nullptr;

    int maxSide = std::max(rgba.cols, rgba.rows);
    double scale = maxSide > 512 ? 512.0 / maxSide : 1.0;
    Mat small;
    if (scale < 1.0) {
        cv::resize(rgba, small, Size(), scale, scale, INTER_AREA);
    } else {
        small = rgba;
    }

    Mat rgb, gray;
    cv::cvtColor(small, rgb, COLOR_RGBA2RGB);
    cv::cvtColor(small, gray, COLOR_RGBA2GRAY);

    double bestScore = 0.0;
    std::vector<Point2f> bestQuad;

    // 策略 1：Otsu 纸张亮域 + HSV 低饱和亮区域（仅当全图确存在亮纸张与暗背景双峰对比时启用）
    Mat kClose = cv::getStructuringElement(MORPH_RECT, Size(11, 11));
    Mat closedGray, blurredGray, otsuMask;
    cv::morphologyEx(gray, closedGray, MORPH_CLOSE, kClose);
    cv::GaussianBlur(closedGray, blurredGray, Size(5, 5), 0);
    double otsuThresh = cv::threshold(blurredGray, otsuMask, 0, 255, THRESH_BINARY | THRESH_OTSU);

    double sumBright = 0.0, sumDark = 0.0;
    int brightCnt = 0, darkCnt = 0;
    for (int r = 0; r < blurredGray.rows; ++r) {
        const uchar *gRow = blurredGray.ptr<uchar>(r);
        const uchar *mRow = otsuMask.ptr<uchar>(r);
        for (int c = 0; c < blurredGray.cols; ++c) {
            if (mRow[c] > 0) {
                sumBright += gRow[c];
                brightCnt++;
            } else {
                sumDark += gRow[c];
                darkCnt++;
            }
        }
    }
    int totalPx = blurredGray.rows * blurredGray.cols;
    double darkRatio = totalPx > 0 ? (double) darkCnt / totalPx : 0.0;
    double meanBright = brightCnt > 0 ? sumBright / brightCnt : 0.0;
    double meanDark = darkCnt > 0 ? sumDark / darkCnt : 0.0;
    bool bimodalContrast = (meanBright - meanDark >= 42.0) && darkRatio >= 0.08 && darkRatio <= 0.72;

    Mat baseEdges;
    cv::Canny(blurredGray, baseEdges, 35, 105);

    if (bimodalContrast) {
        extractQuadFromContours(otsuMask, blurredGray, rgb, baseEdges, small.cols, small.rows, true, bestScore, bestQuad);

        Mat hsv, hsvMask;
        cv::cvtColor(rgb, hsv, COLOR_RGB2HSV);
        int minV = std::max(90, (int) otsuThresh - 15);
        cv::inRange(hsv, Scalar(0, 0, minV), Scalar(180, 85, 255), hsvMask);
        Mat kOpen = cv::getStructuringElement(MORPH_RECT, Size(5, 5));
        Mat kPaperClose = cv::getStructuringElement(MORPH_RECT, Size(9, 9));
        cv::morphologyEx(hsvMask, hsvMask, MORPH_OPEN, kOpen);
        cv::morphologyEx(hsvMask, hsvMask, MORPH_CLOSE, kPaperClose);
        extractQuadFromContours(hsvMask, blurredGray, rgb, baseEdges, small.cols, small.rows, true, bestScore, bestQuad);
    }

    // 策略 2：中值自适应双阈值 Canny（适度形态学核，避免文字行粘连成假纸边）
    int med = computeMedianGray(blurredGray);
    Mat kDil3 = cv::getStructuringElement(MORPH_RECT, Size(3, 3));
    Mat kEdgeClose5 = cv::getStructuringElement(MORPH_RECT, Size(5, 5));
    double low1 = std::max(25.0, 0.45 * med);
    double high1 = std::max(65.0, 1.15 * med);
    const double cannyPairs[2][2] = {{low1, high1}, {35.0, 105.0}};
    for (const auto &pair : cannyPairs) {
        Mat edges;
        cv::Canny(blurredGray, edges, pair[0], pair[1]);
        cv::dilate(edges, edges, kDil3);
        cv::morphologyEx(edges, edges, MORPH_CLOSE, kEdgeClose5);
        extractQuadFromContours(edges, blurredGray, rgb, edges, small.cols, small.rows, false, bestScore, bestQuad);
    }

    // 策略 3：RGB 三通道最大边缘融合（应对彩色桌面与白纸亮度接近场景）
    std::vector<Mat> ch(3);
    cv::split(rgb, ch);
    Mat kClose9 = cv::getStructuringElement(MORPH_RECT, Size(9, 9));
    Mat maxEdges = Mat::zeros(small.rows, small.cols, CV_8UC1);
    for (int i = 0; i < 3; ++i) {
        Mat cClosed, cBlur, cEdge;
        cv::morphologyEx(ch[i], cClosed, MORPH_CLOSE, kClose9);
        cv::GaussianBlur(cClosed, cBlur, Size(5, 5), 0);
        cv::Canny(cBlur, cEdge, 35, 105);
        cv::max(maxEdges, cEdge, maxEdges);
    }
    cv::dilate(maxEdges, maxEdges, kDil3);
    cv::morphologyEx(maxEdges, maxEdges, MORPH_CLOSE, kEdgeClose5);
    extractQuadFromContours(maxEdges, blurredGray, rgb, maxEdges, small.cols, small.rows, false, bestScore, bestQuad);

    if (bestQuad.size() != 4) return nullptr;
    jfloat buf[8];
    for (int i = 0; i < 4; ++i) {
        buf[i * 2] = std::max(0.0f, std::min(1.0f, bestQuad[i].x));
        buf[i * 2 + 1] = std::max(0.0f, std::min(1.0f, bestQuad[i].y));
    }
    jfloatArray out = env->NewFloatArray(8);
    env->SetFloatArrayRegion(out, 0, 8, buf);
    return out;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_benjaminwan_ocrlibrary_DocumentScanner_nativeProcessPage(
        JNIEnv *env, jobject /*thiz*/, jobject srcBitmap, jobject dstBitmap,
        jfloatArray cornersArr, jint mode, jint rotationDeg, jfloat tilt) {
    Mat rgba;
    bitmapToMat(env, srcBitmap, rgba);
    if (rgba.empty()) return JNI_FALSE;

    Mat rotated;
    rotateRgba(rgba, rotated, rotationDeg);
    Mat rgb;
    cv::cvtColor(rotated, rgb, COLOR_RGBA2RGB);

    rotated.release();
    rgba.release();
    AndroidBitmapInfo dstInfo;
    if (AndroidBitmap_getInfo(env, dstBitmap, &dstInfo) < 0) return JNI_FALSE;
    int dstW = (int) dstInfo.width;
    int dstH = (int) dstInfo.height;
    if (dstW <= 0 || dstH <= 0) return JNI_FALSE;

    Mat warped;
    if (cornersArr != nullptr && env->GetArrayLength(cornersArr) == 8) {
        jfloat c[8];
        env->GetFloatArrayRegion(cornersArr, 0, 8, c);
        std::vector<Point2f> srcPts = {
                Point2f(c[0] * rgb.cols, c[1] * rgb.rows),
                Point2f(c[2] * rgb.cols, c[3] * rgb.rows),
                Point2f(c[4] * rgb.cols, c[5] * rgb.rows),
                Point2f(c[6] * rgb.cols, c[7] * rgb.rows)
        };
        std::vector<Point2f> dstPts = {
                Point2f(0.0f, 0.0f),
                Point2f((float) (dstW - 1), 0.0f),
                Point2f((float) (dstW - 1), (float) (dstH - 1)),
                Point2f(0.0f, (float) (dstH - 1))
        };
        Mat M = cv::getPerspectiveTransform(srcPts, dstPts);
        cv::warpPerspective(rgb, warped, M, Size(dstW, dstH), INTER_CUBIC, BORDER_REPLICATE);
    } else if (mode != 0 && std::abs(tilt) >= 1 && std::abs(tilt) <= 5) {
        // Positive image-space line slope needs counterclockwise rotation. Fit all corners.
        const double a = std::abs(tilt) * CV_PI / 180.0;
        const double scale = std::min(dstW / (rgb.cols*cos(a)+rgb.rows*sin(a)),
                                      dstH / (rgb.rows*cos(a)+rgb.cols*sin(a)));
        Mat m = cv::getRotationMatrix2D(Point2f(rgb.cols*.5f, rgb.rows*.5f), tilt, scale);
        m.at<double>(0,2) += (dstW-rgb.cols)*.5;
        m.at<double>(1,2) += (dstH-rgb.rows)*.5;
        cv::warpAffine(rgb, warped, m, Size(dstW,dstH), INTER_CUBIC, BORDER_CONSTANT, Scalar::all(255));
    } else if (rgb.cols != dstW || rgb.rows != dstH) {
        cv::resize(rgb, warped, Size(dstW, dstH), 0, 0, INTER_AREA);
    } else {
        warped = rgb;
    }

    rgb.release();
    Mat out;
    if (mode == 1) {
        enhanceColorWhiteboard(warped, out);
    } else if (mode == 2) {
        enhanceBwScan(warped, out);
    } else {
        out = warped;
    }

    matToBitmap(env, out, dstBitmap);
    return JNI_TRUE;
}
