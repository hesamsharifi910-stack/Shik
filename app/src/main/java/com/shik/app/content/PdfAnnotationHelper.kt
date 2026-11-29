package com.shik.app.content

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream

data class NormalizedPoint(val x: Float, val y: Float)

data class PdfAnnotationStroke(
    val colorArgb: Int,
    val widthFraction: Float,
    val points: List<NormalizedPoint>
)

data class PdfPageEditSpec(
    val originalPageIndex: Int,
    val rotationDegrees: Int = 0,
    val strokes: List<PdfAnnotationStroke> = emptyList()
)

object PdfAnnotationHelper {
    fun exportEditedPdf(
        context: Context,
        sourceItem: ShikContentItem,
        pages: List<PdfPageEditSpec>
    ): Result<Unit> = runCatching {
        require(pages.isNotEmpty()) { "A PDF must keep at least one page." }
        val pfd = sourceItem.filePath?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
            ?: sourceItem.uri?.let { context.contentResolver.openFileDescriptor(it, "r") }
            ?: throw IllegalStateException("Cannot open source PDF for saving.")

        val tempOut = File(context.cacheDir, "shik_pdf_edit_${System.nanoTime()}.pdf")
        val document = PdfDocument()
        try {
            PdfRenderer(pfd).use { renderer ->
                pages.forEachIndexed { outIndex, spec ->
                    require(spec.originalPageIndex in 0 until renderer.pageCount)
                    renderer.openPage(spec.originalPageIndex).use { srcPage ->
                        val renderWidth = (srcPage.width * 2).coerceIn(720, 2000)
                        val scale = renderWidth.toFloat() / srcPage.width.coerceAtLeast(1)
                        val renderHeight = (srcPage.height * scale).toInt().coerceIn(300, 3000)

                        val rawBitmap = Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.ARGB_8888)
                        rawBitmap.eraseColor(android.graphics.Color.WHITE)
                        srcPage.render(rawBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val normRot = ((spec.rotationDegrees % 360) + 360) % 360
                        val rotatedBitmap = if (normRot != 0) {
                            val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
                            Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                                .also { if (it !== rawBitmap) rawBitmap.recycle() }
                        } else {
                            rawBitmap
                        }

                        val pageWidth = rotatedBitmap.width
                        val pageHeight = rotatedBitmap.height
                        val outPageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, outIndex + 1).create()
                        val outPage = document.startPage(outPageInfo)
                        try {
                            val canvas: Canvas = outPage.canvas
                            canvas.drawBitmap(rotatedBitmap, 0f, 0f, null)

                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            spec.strokes.forEach { stroke ->
                                if (stroke.points.isEmpty()) return@forEach
                                paint.color = stroke.colorArgb
                                paint.strokeWidth = (stroke.widthFraction * pageWidth).coerceAtLeast(3f)
                                val path = Path()
                                val first = stroke.points.first()
                                path.moveTo(first.x * pageWidth, first.y * pageHeight)
                                if (stroke.points.size == 1) {
                                    path.lineTo(first.x * pageWidth + 0.5f, first.y * pageHeight + 0.5f)
                                } else {
                                    for (i in 1 until stroke.points.size) {
                                        val pt = stroke.points[i]
                                        path.lineTo(pt.x * pageWidth, pt.y * pageHeight)
                                    }
                                }
                                canvas.drawPath(path, paint)
                            }
                        } finally {
                            document.finishPage(outPage)
                            rotatedBitmap.recycle()
                        }
                    }
                }
            }

            FileOutputStream(tempOut).use { fos ->
                document.writeTo(fos)
                fos.fd.sync()
            }
            FileManagerRepository.writeTempFileBackToItem(context, sourceItem, tempOut)
        } finally {
            runCatching { document.close() }
            runCatching { pfd.close() }
            runCatching { tempOut.delete() }
        }
    }
}
