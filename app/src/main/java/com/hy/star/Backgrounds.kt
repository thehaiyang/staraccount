package com.hy.star

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

// Card backgrounds (docs/card-backgrounds.md): a wallet card can wear a picture instead of its colour.
// identity.bg = an official picture (ships in the APK), identity.pic = the user's own picture by content id.
// Only the big wallet card face shows the picture. Everything outside it that is derived from the card colour (glow,
// shadows, chips, ticks, small cards, map threads, the form tint) follows the cover via CardTints (2.8).

/** An official background: the repo root backgrounds/<id>.jpg, packaged as assets/backgrounds/<id>.jpg (build.gradle.kts). */
data class OfficialBg(val id: String, val name: String) { val asset get() = "backgrounds/$id.jpg" }

object OfficialBackgrounds {
  /** Same ids, order and names as BGS in app.js and Backgrounds.swift. Empty: no official pictures are shipped,
   *  users pick their own. Ids b1–b3 are retired, never reuse them. */
  val all: List<OfficialBg> = emptyList()
  fun byId(id: String?): OfficialBg? = id?.let { k -> all.firstOrNull { it.id == k } }
}

/** The user's own pictures: filesDir/pics/<id>.jpg, one file per picture however many cards wear it. */
object CardPics {
  const val RATIO = 1.586f
  const val WIDTH = 1080
  const val QUALITY = 82
  private var dir: File? = null
  private var app: Context? = null
  /** ids whose file is on this device. Compose state, so a card redraws when sync brings its picture down. */
  private val here = mutableStateMapOf<String, Boolean>()
  /** decoded pictures by key ("pic:<id>" / "bg:<id>"), so swiping the deck never decodes a JPEG twice */
  private val cache = ConcurrentHashMap<String, ImageBitmap>()

  /** At launch: learn which pictures are here and delete the ones no card points at any more. Not at delete time,
   *  so 撤销 still finds its picture; a picked-then-cancelled picture goes the same way. */
  fun init(ctx: Context, live: Set<String>) {
    if (dir != null) return   // once per process: an activity re-created later must not prune what 撤销 may bring back
    app = ctx.applicationContext
    val d = File(ctx.filesDir, "pics").also { dir = it }
    d.listFiles()?.forEach { f ->
      val id = f.name.removeSuffix(".jpg")
      if (!f.name.endsWith(".jpg") || id !in live) runCatching { f.delete() } else here[id] = true
    }
  }

  fun has(id: String?): Boolean = id != null && here[id] == true
  private fun file(id: String) = File(dir ?: File(app!!.filesDir, "pics"), "$id.jpg")
  /** the stored JPEG (for the WebDAV upload); null when it isn't here. Blocking: call on IO. */
  fun bytes(id: String): ByteArray? = if (!validPicId(id)) null else runCatching { file(id).takeIf { it.exists() }?.readBytes() }.getOrNull()

  /** Stores JPEG bytes under their content id and returns it. Bytes from the server are only kept when they decode. */
  suspend fun store(jpeg: ByteArray): String? {
    val id = picId(jpeg)
    val ok = withContext(Dispatchers.IO) {
      runCatching {
        val f = file(id)
        if (!f.exists()) {
          val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
          BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
          if (o.outWidth <= 0) return@runCatching false
          f.parentFile?.mkdirs()
          val tmp = File(f.parentFile, "$id.tmp"); tmp.writeBytes(jpeg); tmp.renameTo(f)
        }
        true
      }.getOrDefault(false)
    }
    if (!ok) return null
    here[id] = true
    return id
  }

  /** What a card shows: its own picture when the file is here, else an official one this build knows, else
   *  null (the colour). Unknown / missing never errors. Reads Compose state. */
  fun keyFor(i: Identity): String? = when {
    has(i.pic) -> "pic:${i.pic}"
    OfficialBackgrounds.byId(i.bg) != null -> "bg:${i.bg}"
    else -> null
  }
  fun cached(key: String): ImageBitmap? = cache[key]
  suspend fun load(key: String): ImageBitmap? = cache[key] ?: withContext(Dispatchers.IO) {
    runCatching {
      val (kind, id) = key.split(':', limit = 2)
      val bmp = if (kind == "pic") file(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        else OfficialBackgrounds.byId(id)?.let { b -> app?.assets?.open(b.asset)?.use { BitmapFactory.decodeStream(it) } }
      bmp?.asImageBitmap()?.also { it.prepareToDraw(); cache[key] = it }
    }.getOrNull()
  }

  /** The representative colour of a picture (CardTints), from a small decode of its file. Blocking: call on IO. */
  internal fun tintOf(key: String): String? = runCatching {
    val (kind, id) = key.split(':', limit = 2)
    val o = BitmapFactory.Options().apply { inSampleSize = 16 }
    val bmp = (if (kind == "pic") file(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path, o) }
      else OfficialBackgrounds.byId(id)?.let { b -> app?.assets?.open(b.asset)?.use { BitmapFactory.decodeStream(it, null, o) } })
      ?: return@runCatching null
    val w = 32; val h = 20
    val small = Bitmap.createScaledBitmap(bmp, w, h, true)
    val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h)
    pictureTint(px)
  }.getOrNull()

  /** A photo from the Photo Picker → center-cropped to the card ratio, 1080 px wide, JPEG 82, stored. Returns its id,
   *  null when the picture can't be opened. EXIF rotation is applied (ImageDecoder does it itself on 28+). */
  suspend fun fromUri(ctx: Context, uri: Uri): String? {
    val jpeg = withContext(Dispatchers.IO) {
      runCatching {
        val cr = ctx.contentResolver
        val src: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
          ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            dec.setTargetSampleSize(sample(info.size.width, info.size.height))
          }
        } else {
          val raw = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
          val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
          BitmapFactory.decodeByteArray(raw, 0, raw.size, b)
          if (b.outWidth <= 0 || b.outHeight <= 0) return@runCatching null
          val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample(b.outWidth, b.outHeight) }) ?: return@runCatching null
          val m = exifMatrix(runCatching { ExifInterface(raw.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL))
          if (m == null) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        encode(src)
      }.getOrNull()
    } ?: return null
    return store(jpeg)
  }

  /** the framework ExifInterface has no rotationDegrees: the 8 orientations as a matrix, null = upright */
  private fun exifMatrix(o: Int): Matrix? = when (o) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { setScale(-1f, 1f) }
    ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { setRotate(180f) }
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { setScale(1f, -1f) }
    ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { setRotate(90f); postScale(-1f, 1f) }
    ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { setRotate(90f) }
    ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { setRotate(-90f); postScale(-1f, 1f) }
    ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { setRotate(-90f) }
    else -> null
  }

  /** keep decoding cheap: halve while the picture stays at least twice the card size */
  private fun sample(w: Int, h: Int): Int {
    val th = (WIDTH / RATIO).roundToInt()
    var k = 1
    while (w / (k * 2) >= WIDTH && h / (k * 2) >= th) k *= 2
    return k
  }

  private fun encode(src: Bitmap): ByteArray {
    val w = src.width; val h = src.height
    require(w > 0 && h > 0)
    var sw = w.toFloat(); var sh = w / RATIO
    if (sh > h) { sh = h.toFloat(); sw = h * RATIO }
    val x = ((w - sw) / 2).roundToInt().coerceIn(0, w - 1); val y = ((h - sh) / 2).roundToInt().coerceIn(0, h - 1)
    val crop = Bitmap.createBitmap(src, x, y, sw.roundToInt().coerceIn(1, w - x), sh.roundToInt().coerceIn(1, h - y))
    val out = Bitmap.createScaledBitmap(crop, WIDTH, (WIDTH / RATIO).roundToInt(), true)
    return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
  }
}

/** One colour that stands for a picture (same recipe as pictureTint in app.js and Backgrounds.swift), from the downscaled
 *  pixels: neutral when under 30 % of them are colourful (2.8.1: a few red pixels used to pull a grey photo to brown),
 *  else the dominant hue (12 bins ± 1, weighted by saturation × brightness); brightness kept in 0.42–0.82. */
fun pictureTint(argb: IntArray): String {
  val hsv = FloatArray(3)
  var nr = 0; var ng = 0; var nb = 0; var nn = 0
  val bins = DoubleArray(12)
  val cr = ArrayList<Int>(); val cbin = ArrayList<Int>(); val cw = ArrayList<Double>()
  for (p in argb) {
    val r = p shr 16 and 0xff; val g = p shr 8 and 0xff; val b = p and 0xff
    android.graphics.Color.RGBToHSV(r, g, b, hsv)
    if (hsv[1] >= 0.25f && hsv[2] >= 0.2f) {
      val bin = (hsv[0] / 30f).toInt() % 12; val w = (hsv[1] * hsv[2]).toDouble()
      cr.add(p); cbin.add(bin); cw.add(w); bins[bin] += w
    } else { nr += r; ng += g; nb += b; nn++ }
  }
  if (cr.size < 0.3 * argb.size) {
    if (nn == 0) return "#3a3a3c"
    android.graphics.Color.RGBToHSV(nr / nn, ng / nn, nb / nn, hsv)
    hsv[1] = minOf(hsv[1], 0.12f)
  } else {
    fun sc(i: Int) = bins[(i + 11) % 12] + bins[i] + bins[(i + 1) % 12]
    val top = (0 until 12).maxByOrNull { sc(it) } ?: 0
    var sr = 0.0; var sg = 0.0; var sb = 0.0; var sw = 0.0
    for (k in cr.indices) {
      val d = kotlin.math.abs(cbin[k] - top)
      if (minOf(d, 12 - d) > 1) continue
      val p = cr[k]; val w = cw[k]
      sr += (p shr 16 and 0xff) * w; sg += (p shr 8 and 0xff) * w; sb += (p and 0xff) * w; sw += w
    }
    if (sw <= 0) return "#3a3a3c"
    android.graphics.Color.RGBToHSV((sr / sw).roundToInt(), (sg / sw).roundToInt(), (sb / sw).roundToInt(), hsv)
    hsv[1] = minOf(0.85f, hsv[1] * 1.25f + 0.05f)
  }
  hsv[2] = hsv[2].coerceIn(0.42f, 0.82f)
  return String.format("#%06x", android.graphics.Color.HSVToColor(hsv) and 0xffffff)
}

/** The colour everything outside the card face uses (2.8): for a card wearing a picture, the picture's representative
 *  colour; otherwise (and until it is ready) the card's own colour. Computed once per picture on IO, cached by
 *  "pic:<id>" / "bg:<id>" for the process. Compose state, so the glow and chips change when it arrives. */
object CardTints {
  private val tints = mutableStateMapOf<String, String>()
  /** asked for already: a picture that can't be read isn't decoded again every frame */
  private val asked = ConcurrentHashMap<String, Boolean>()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  fun hexFor(i: Identity): String {
    val key = CardPics.keyFor(i) ?: return i.color
    tints[key]?.let { return it }
    if (asked.putIfAbsent(key, true) == null) scope.launch {
      val c = CardPics.tintOf(key) ?: return@launch
      withContext(Dispatchers.Main) { tints[key] = c }
    }
    return i.color
  }
}

/** the card colour for glows, shadows, chips, ticks, threads and small cards: follows the cover (CardTints) */
fun cardHex(i: Identity): String = CardTints.hexFor(i)
fun cardColor(i: Identity): androidx.compose.ui.graphics.Color = hex(cardHex(i))
