import java.awt.AlphaComposite
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.kotlin.plugin.serialization")
}

// 签名：有环境变量就用，没有就用 debug key，本地构建不受影响
val ksFile = System.getenv("STAR_KEYSTORE")?.let { file(it) }
val ksPass = System.getenv("STAR_KEYSTORE_PASSWORD")

android {
  namespace = "com.hy.star"
  compileSdk {
    version = release(37)
  }

  defaultConfig {
    applicationId = "com.hy.star"
    ndk {
      // debug 带 x86_64 以便在模拟器上验证，release 只留真机 ABI
      abiFilters += listOf("arm64-v8a")
    }
    minSdk = 26
    targetSdk = 36
    versionCode = (System.getenv("STAR_BUILD") ?: "1").toInt()
    // 1.0.0: a real number, so 检查更新 (GitHub Releases) works on ordinary builds; CI test builds pass "dev"
    versionName = System.getenv("STAR_VERSION") ?: "1.0.0"
  }

  signingConfigs {
    if (ksFile != null && ksFile.exists() && ksPass != null) {
      create("release") {
        storeFile = ksFile
        storePassword = ksPass
        keyAlias = "star"
        keyPassword = ksPass
        enableV1Signing = true
        enableV2Signing = true
      }
    }
  }

  buildTypes {
    debug {
      ndk {
        abiFilters += listOf("x86_64")
      }
    }
    release {
      optimization {
        enable = true
      }
      signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures { compose = true }
  // Ente 的备份用 Argon2id 且默认 1 GiB 内存，单测需要更大的堆
  testOptions {
    unitTests.all {
      it.maxHeapSize = "3g"
    }
  }
  packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
  // 跨端备份测试向量（web / iOS / Android 共用同一份）
  sourceSets["test"].resources.srcDir("../tools/testvectors")
}

dependencies {
  val bom = platform("androidx.compose:compose-bom:2025.06.00")
  implementation(bom)
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.foundation:foundation")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation("androidx.core:core-ktx:1.16.0")
  // 应用锁 / 导出校验：BiometricPrompt（指纹 / 面容，或锁屏密码）
  implementation("androidx.biometric:biometric:1.1.0")
  implementation("androidx.fragment:fragment-ktx:1.8.9")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  // 安装 Compose / Material3 AAR 里自带的 baseline profile，避免侧载包前几天卡顿
  implementation("androidx.profileinstaller:profileinstaller:1.4.1")
  // 启动屏：系统 splash + Compose「星轨划过」过渡
  implementation("androidx.core:core-splashscreen:1.0.1")
  // OTP：扫码（zxing）与 Stratum 备份解密（Argon2id 来自 BouncyCastle）
  implementation("com.journeyapps:zxing-android-embedded:4.3.0")
  implementation("org.bouncycastle:bcprov-jdk18on:1.80")
  // AuthPlus 的备份是 SQLCipher 加密库，用它只读打开；release 只留 arm64 控制体积
  implementation("net.zetetic:sqlcipher-android:4.7.2")
  implementation("androidx.sqlite:sqlite:2.4.0")
  testImplementation("junit:junit:4.13.2")
}

// ---------------------------------------------------------------------------------------------
// 站点图标：复用 icons/ 目录，构建时打进 assets
abstract class CopyIcons : DefaultTask() {
  @get:InputDirectory abstract val source: DirectoryProperty
  @get:OutputDirectory abstract val outputDir: DirectoryProperty
  @TaskAction fun run() {
    val out = outputDir.get().asFile.resolve("icons")
    out.deleteRecursively(); out.mkdirs()
    source.get().asFile.listFiles { f -> f.name.endsWith(".png") }?.forEach { it.copyTo(out.resolve(it.name), true) }
  }
}

// 官方卡片背景：backgrounds/ → assets/backgrounds/<id>.jpg
abstract class CopyBackgrounds : DefaultTask() {
  @get:InputDirectory abstract val source: DirectoryProperty
  @get:OutputDirectory abstract val outputDir: DirectoryProperty
  @TaskAction fun run() {
    val out = outputDir.get().asFile.resolve("backgrounds")
    out.deleteRecursively(); out.mkdirs()
    source.get().asFile.listFiles { f -> f.name.endsWith(".jpg") }?.forEach { it.copyTo(out.resolve(it.name), true) }
  }
}

// 启动图标：一张源图 icon-src/icon-star-1024.png，构建时生成各密度 mipmap
abstract class GenLauncherIcons : DefaultTask() {
  @get:InputFile abstract val source: RegularFileProperty
  @get:InputFile abstract val classicSource: RegularFileProperty
  @get:OutputDirectory abstract val outputDir: DirectoryProperty

  @TaskAction fun run() {
    val src = ImageIO.read(source.get().asFile)
    val classic = ImageIO.read(classicSource.get().asFile)
    val root = outputDir.get().asFile
    root.deleteRecursively()

    fun scaled(img: BufferedImage, n: Int): BufferedImage {
      var cur = img
      while (cur.width / 2 >= n) {
        val h = BufferedImage(cur.width / 2, cur.height / 2, BufferedImage.TYPE_INT_ARGB)
        val g = h.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(cur, 0, 0, h.width, h.height, null); g.dispose(); cur = h
      }
      val o = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB)
      val g = o.createGraphics()
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
      g.drawImage(cur, 0, 0, n, n, null); g.dispose()
      return o
    }

    val dens = mapOf("mdpi" to 1.0, "hdpi" to 1.5, "xhdpi" to 2.0, "xxhdpi" to 3.0, "xxxhdpi" to 4.0)

    fun adaptive(img: BufferedImage, k: Double): BufferedImage {
      val full = (108 * k).toInt(); val inner = (86 * k).toInt(); val off = (full - inner) / 2
      val art = scaled(img, inner)
      val bg = BufferedImage(full, full, BufferedImage.TYPE_INT_ARGB)
      for (y in 0 until full) for (x in 0 until full) {
        val sx = (x - off).coerceIn(0, inner - 1); val sy = (y - off).coerceIn(0, inner - 1)
        bg.setRGB(x, y, art.getRGB(sx, sy) or (0xff shl 24))
      }
      return bg
    }

    for ((d, k) in dens) {
      val dir = root.resolve("mipmap-$d"); dir.mkdirs()
      ImageIO.write(adaptive(src, k), "png", dir.resolve("ic_launcher_art.png"))
      ImageIO.write(adaptive(classic, k), "png", dir.resolve("ic_launcher_classic_art.png"))
      ImageIO.write(scaled(src, (48 * k).toInt()), "png", dir.resolve("ic_launcher_flat.png"))
    }

    fun rounded(n: Int, img: BufferedImage = src): BufferedImage {
      val art = scaled(img, n)
      val o = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB)
      val g = o.createGraphics()
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
      g.fill(RoundRectangle2D.Float(0f, 0f, n.toFloat(), n.toFloat(), n * 0.45f, n * 0.45f))
      g.composite = AlphaComposite.SrcIn
      g.drawImage(art, 0, 0, null); g.dispose()
      return o
    }

    val nodpi = root.resolve("drawable-nodpi"); nodpi.mkdirs()
    ImageIO.write(rounded(512), "png", nodpi.resolve("atlas_rounded_icon.png"))
    ImageIO.write(rounded(512, classic), "png", nodpi.resolve("atlas_rounded_icon_classic.png"))
    for ((img, name) in listOf(src to "atlas_splash_icon", classic to "atlas_splash_icon_classic")) {
      val box = 864; val n = 384
      val o = BufferedImage(box, box, BufferedImage.TYPE_INT_ARGB)
      val g = o.createGraphics(); g.drawImage(rounded(n, img), (box - n) / 2, (box - n) / 2, null); g.dispose()
      ImageIO.write(o, "png", nodpi.resolve("$name.png"))
    }

    val any = root.resolve("mipmap-anydpi-v26"); any.mkdirs()
    val xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
  <background android:drawable="@mipmap/ic_launcher_art"/>
  <foreground android:drawable="@android:color/transparent"/>
</adaptive-icon>
"""
    any.resolve("ic_launcher.xml").writeText(xml)
    any.resolve("ic_launcher_round.xml").writeText(xml)
    val classicXml = xml.replace("@mipmap/ic_launcher_art", "@mipmap/ic_launcher_classic_art")
    any.resolve("ic_launcher_classic.xml").writeText(classicXml)
    any.resolve("ic_launcher_classic_round.xml").writeText(classicXml)
  }
}

val copyIcons = tasks.register<CopyIcons>("copyPresetIcons") {
  source.set(rootProject.layout.projectDirectory.dir("icons"))
}
val copyBackgrounds = tasks.register<CopyBackgrounds>("copyCardBackgrounds") {
  source.set(rootProject.layout.projectDirectory.dir("backgrounds"))
}
val genLauncher = tasks.register<GenLauncherIcons>("genLauncherIcons") {
  source.set(rootProject.layout.projectDirectory.file("icon-src/icon-star-1024.png"))
  classicSource.set(rootProject.layout.projectDirectory.file("icon-src/icon-classic-1024.png"))
}

androidComponents {
  onVariants { v ->
    v.sources.assets?.addGeneratedSourceDirectory(copyIcons, CopyIcons::outputDir)
    v.sources.assets?.addGeneratedSourceDirectory(copyBackgrounds, CopyBackgrounds::outputDir)
    v.sources.res?.addGeneratedSourceDirectory(genLauncher, GenLauncherIcons::outputDir)
  }
}
