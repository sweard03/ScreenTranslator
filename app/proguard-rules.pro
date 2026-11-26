# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# --- ML Kit Text Recognition / Translation -------------------------------------
# Модели обращаются к реализациям по имени класса (SPI), поэтому реализации
# нельзя переименовывать/удалять.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-dontwarn com.google.mlkit.**

# --- Room -----------------------------------------------------------------------
# Room генерирует код и обращается к полям сущности по имени.
-keep class com.example.data.local.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { public *; }

# --- Модели приложения ----------------------------------------------------------
# data-классы используются как параметры и в статусе перевода.
-keep class com.example.core.model.** { *; }

# --- kotlinx.coroutines / OkHttp -------------------------------------------------
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Сохраняем имена файлов и номер строки в стектрейсе, но скрываем путь исходника:
# он раскрывает структуру проекта.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
