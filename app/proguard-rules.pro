# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in E:\Android\android-sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Scene navigation instantiates destinations by name and no-arg constructor.
-keep,allowoptimization class * extends com.hippo.scene.SceneFragment { public <init>(); }

# Settings headers refer to their fragments by class name in XML.
-keep,allowoptimization class com.hippo.ehviewer.ui.fragment.** extends androidx.preference.PreferenceFragmentCompat {
    public <init>();
}

# greenDAO looks up TABLENAME and the generated nested Properties by reflection.
-keep,allowoptimization class com.hippo.ehviewer.dao.** extends org.greenrobot.greendao.AbstractDao {
    public static final java.lang.String TABLENAME;
}
-keep,allowoptimization class com.hippo.ehviewer.dao.**$Properties {
    public static org.greenrobot.greendao.Property *;
}

# WorkManager and Firebase discover these constructors at runtime.
-keep,allowoptimization class * extends androidx.room.RoomDatabase { <init>(); }
-keep,allowoptimization class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# libimage constructs the image wrapper through JNI.
-keep,allowoptimization class com.hippo.lib.image.Image1 { <init>(long,int,int,int); }

# liba7zip-extract-lite looks up its Java archive classes and stream helpers
# by name, including wrappers that are instantiated only from native code.
-keep,allowoptimization class com.hippo.a7zip.** { *; }

# Fastjson bundles optional desktop and server JSON codecs. The application
# uses Android-compatible JSON types and has no models using these codecs.
-dontwarn java.awt.Color
-dontwarn java.awt.Font
-dontwarn java.awt.Point
-dontwarn java.awt.Rectangle
-dontwarn javax.money.CurrencyUnit
-dontwarn javax.money.Monetary
-dontwarn org.javamoney.moneta.Money
-dontwarn org.joda.time.**
-dontwarn springfox.documentation.spring.web.json.Json
