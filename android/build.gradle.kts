plugins {
    id("com.android.application") version "9.5.1" apply false
    // AGP 9는 Kotlin을 내장한다. 아래는 Kotlin 버전 고정용으로만 선언한다.
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
