package app.hitomi.core.lib.image

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.ImageDecoder.ALLOCATOR_DEFAULT
import android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
import android.graphics.ImageDecoder.DecodeException
import android.graphics.ImageDecoder.ImageInfo
import android.graphics.ImageDecoder.Source
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import app.hitomi.Analytics
import app.hitomi.EhApplication
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min


class Image private constructor(
    source: InputStream?,
    drawable: Drawable? = null,
    val hardware: Boolean = false,
    private val onRelease: () -> Unit? = {},
) {
    private var mObtainedDrawable: Drawable?
    private var mBitmap: Bitmap? = null
    private var mReferences = 0

    init {
        mObtainedDrawable = null
        source?.let { input ->
            mObtainedDrawable = decodeInputStream(input, hardware)
        }
        if (mObtainedDrawable == null) {
            mObtainedDrawable = drawable
                ?: throw IllegalArgumentException("数据解码出错")
        }
    }

    val animated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        mObtainedDrawable is AnimatedImageDrawable
    } else {
        mObtainedDrawable is AnimationDrawable
    }
    val width =
        (mObtainedDrawable as? BitmapDrawable)?.bitmap?.width ?: mObtainedDrawable!!.intrinsicWidth
    val height = (mObtainedDrawable as? BitmapDrawable)?.bitmap?.height
        ?: mObtainedDrawable!!.intrinsicHeight
    val isRecycled: Boolean
        get() = mObtainedDrawable == null

    private var started = false

    @Synchronized
    fun recycle() {
        val current = mObtainedDrawable ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (current is AnimatedImageDrawable) {
                current.stop()
            }
        }
        if (current is AnimationDrawable) {
            current.stop()
        }
        if (current is BitmapDrawable) {
            val bmp = current.bitmap
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
        current.callback = null
        mObtainedDrawable = null
        mBitmap?.let { bmp ->
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
        mBitmap = null
        started = false
        onRelease.invoke()
    }

    private fun prepareBitmap() {
        if (mBitmap != null && !mBitmap!!.isRecycled) return
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        mBitmap = createBitmap(w, h)
    }

    private fun updateBitmap() {
        val current = mObtainedDrawable ?: return
        prepareBitmap()
        val bmp = mBitmap ?: return
        bmp.eraseColor(Color.TRANSPARENT)
        current.setBounds(0, 0, bmp.width, bmp.height)
        current.draw(Canvas(bmp))
    }

    @Synchronized
    fun obtain(): Boolean {
        return if (isRecycled) {
            false
        } else {
            ++mReferences
            true
        }
    }

    @Synchronized
    fun release() {
        --mReferences
        if (mReferences <= 0 && !isRecycled) {
            recycle()
        }
    }

    fun getDrawable(): Drawable {
        check(obtain()) { "Recycled!" }
        return mObtainedDrawable as Drawable
    }

    @Synchronized
    fun texImage(init: Boolean, offsetX: Int, offsetY: Int, width: Int, height: Int) {
        check(!hardware) { "Hardware buffer cannot be used in glgallery" }
        val current = mObtainedDrawable ?: return
        var tempBitmap: Bitmap? = null
        try {
            val bitmap: Bitmap = if (animated) {
                updateBitmap()
                mBitmap ?: return
            } else if (current is BitmapDrawable) {
                val bmp = current.bitmap
                if (bmp == null || bmp.isRecycled) return
                bmp
            } else {
                val w = current.intrinsicWidth.coerceAtLeast(1)
                val h = current.intrinsicHeight.coerceAtLeast(1)
                val stickerBitmap = createBitmap(w, h)
                tempBitmap = stickerBitmap
                val canvas = Canvas(stickerBitmap)
                current.setBounds(0, 0, stickerBitmap.width, stickerBitmap.height)
                current.draw(canvas)
                stickerBitmap
            }
            if (bitmap.isRecycled) return
            nativeTexImage(
                bitmap,
                init,
                offsetX,
                offsetY,
                width,
                height
            )
        } catch (e: ClassCastException) {
            Analytics.recordException(e)
        } finally {
            tempBitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    @Synchronized
    fun start() {
        if (!started) {
            val current = mObtainedDrawable ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && current is AnimatedImageDrawable) {
                current.start()
                started = true
            } else if (current is AnimationDrawable) {
                current.start()
                started = true
            }
        }
    }

    val delay: Int
        get() {
            if (animated)
                return 10
            return 0
        }

    @get:SuppressWarnings("deprecation")
    val isOpaque: Boolean
        get() {
            return mObtainedDrawable?.opacity == PixelFormat.OPAQUE
        }

    companion object {
        var screenWidth: Int = 0
        var screenHeight: Int = 0

        @JvmStatic
        fun initialize(ehApplication: EhApplication) {
            screenWidth = ehApplication.resources.displayMetrics.widthPixels
            screenHeight = ehApplication.resources.displayMetrics.heightPixels
        }

        private fun decodeWithBitmapFactory(
            bytes: ByteArray?,
            fileStream: FileInputStream?,
            simpleSize: Int?
        ): Drawable {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                if (simpleSize != null && simpleSize > 1) {
                    inSampleSize = simpleSize
                }
            }
            val bitmap = if (bytes != null) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } else if (fileStream != null) {
                BitmapFactory.decodeStream(fileStream, null, options)
            } else {
                null
            } ?: throw IllegalArgumentException("BitmapFactory 解码返回空")
            val finalBitmap = if (bitmap.config != Bitmap.Config.ARGB_8888) {
                val converted = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                if (converted != null) {
                    bitmap.recycle()
                    converted
                } else {
                    bitmap
                }
            } else {
                bitmap
            }
            return finalBitmap.toDrawable(EhApplication.getInstance().resources)
        }

        private fun decodeInputStream(source: InputStream, hardware: Boolean): Drawable {
            val fileStream = source as? FileInputStream
            val bytes: ByteArray?
            val sizeBytes: Long
            if (fileStream != null) {
                val channelSize = try {
                    fileStream.channel.size()
                } catch (_: IOException) {
                    -1L
                }
                if (channelSize > 0L) {
                    bytes = null
                    sizeBytes = channelSize
                } else {
                    bytes = source.readBytes()
                    sizeBytes = bytes.size.toLong()
                }
            } else {
                bytes = source.readBytes()
                sizeBytes = bytes.size.toLong()
            }

            val simpleSize: Int? = if (sizeBytes > 10_485_760L) {
                (sizeBytes / 10_485_760L + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val buffer: ByteBuffer = if (bytes != null) {
                    ByteBuffer.wrap(bytes)
                } else {
                    try {
                        fileStream!!.channel.map(FileChannel.MapMode.READ_ONLY, 0, sizeBytes)
                    } catch (_: IOException) {
                        fileStream!!.channel.position(0)
                        ByteBuffer.wrap(fileStream.readBytes())
                    }
                }
                val decodeWithAllocator: (Int) -> Drawable = { allocatorMode ->
                    val src = ImageDecoder.createSource(buffer.duplicate())
                    ImageDecoder.decodeDrawable(src) { decoder: ImageDecoder, info: ImageInfo, _: Source ->
                        decoder.allocator = allocatorMode
                        val targetW = screenWidth
                        val targetH = screenHeight
                        val screenSample = if (targetW > 0 && targetH > 0) {
                            min(info.size.width / targetW, info.size.height / targetH).coerceAtLeast(1)
                        } else {
                            1
                        }
                        decoder.setTargetSampleSize(max(screenSample, simpleSize ?: 1))
                    }
                }
                try {
                    val primaryAllocator = if (hardware) ALLOCATOR_DEFAULT else ALLOCATOR_SOFTWARE
                    return decodeWithAllocator(primaryAllocator)
                } catch (e: DecodeException) {
                    if (hardware) {
                        try {
                            return decodeWithAllocator(ALLOCATOR_SOFTWARE)
                        } catch (_: Exception) {
                            // Fall through to BitmapFactory
                        }
                    }
                    try {
                        if (bytes != null) {
                            return decodeWithBitmapFactory(bytes, null, simpleSize)
                        } else {
                            fileStream!!.channel.position(0)
                            return decodeWithBitmapFactory(null, fileStream, simpleSize)
                        }
                    } catch (fallbackException: Exception) {
                        Analytics.recordException(fallbackException)
                        throw Exception("Android 9+ 解码失败", e)
                    }
                }
            } else {
                return if (bytes != null) {
                    decodeWithBitmapFactory(bytes, null, simpleSize)
                } else {
                    decodeWithBitmapFactory(null, fileStream, simpleSize)
                }
            }
        }

        @JvmStatic
        fun decode(stream: FileInputStream, hardware: Boolean = true): Image? {
            return decode(stream as InputStream, hardware)
        }

        @JvmStatic
        fun decode(stream: InputStream, hardware: Boolean = true): Image? {
            try {
                return Image(stream, hardware = hardware)
            } catch (e: Exception) {
                e.printStackTrace()
                Analytics.recordException(e)
                return null
            }
        }

        @JvmStatic
        fun decode(drawable: Drawable?, hardware: Boolean = true): Image? {
            try {
                return Image(null, drawable, hardware = hardware)
            } catch (e: Exception) {
                e.printStackTrace()
                Analytics.recordException(e)
                return null
            }
        }

        @JvmStatic
        fun create(bitmap: Bitmap): Image? {
            try {
                return Image(null, bitmap.toDrawable(Resources.getSystem()), false)
            } catch (e: Exception) {
                e.printStackTrace()
                return null
            }
        }

        @JvmStatic
        private external fun nativeRender(
            bitmap: Bitmap,
            srcX: Int, srcY: Int, dst: Bitmap, dstX: Int, dstY: Int,
            width: Int, height: Int,
        )

        @JvmStatic
        private external fun nativeTexImage(
            bitmap: Bitmap,
            init: Boolean,
            offsetX: Int,
            offsetY: Int,
            width: Int,
            height: Int,
        )
    }
}