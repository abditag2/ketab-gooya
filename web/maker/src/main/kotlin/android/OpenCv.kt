// The app has OpenCV 5 for Android; the server has 4.9, where these functions are in Imgproc and the library is loaded differently.
package org.opencv.geometry

import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.RotatedRect
import org.opencv.imgproc.Imgproc

object Geometry {
  fun minAreaRect(points: MatOfPoint2f): RotatedRect = Imgproc.minAreaRect(points)
  fun boxPoints(box: RotatedRect, points: Mat) = Imgproc.boxPoints(box, points)
  fun contourArea(contour: Mat): Double = Imgproc.contourArea(contour)
  fun arcLength(curve: MatOfPoint2f, closed: Boolean): Double = Imgproc.arcLength(curve, closed)
}
