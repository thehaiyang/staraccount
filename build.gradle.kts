// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // 星图的备份模型用 kotlinx.serialization（与 Kotlin 2.2.10 同版本）
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
