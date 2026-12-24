# Project specific ProGuard / R8 rules for Hitomi.

# Scene navigation instantiates destinations by name and no-arg constructor.
-keep,allowoptimization class * extends app.hitomi.core.scene.SceneFragment { public <init>(); }

# Settings headers refer to their fragments by class name in XML.
-keep,allowoptimization class app.hitomi.ui.fragment.** extends androidx.preference.PreferenceFragmentCompat {
    public <init>();
}

# greenDAO looks up TABLENAME and the generated nested Properties by reflection.
-keep,allowoptimization class app.hitomi.dao.** extends org.greenrobot.greendao.AbstractDao {
    public static final java.lang.String TABLENAME;
}
-keep,allowoptimization class app.hitomi.dao.**$Properties {
    public static org.greenrobot.greendao.Property *;
}

# WorkManager and Firebase discover these constructors at runtime.
-keep,allowoptimization class * extends androidx.room.RoomDatabase { <init>(); }
-keep,allowoptimization class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# libimage constructs the image wrapper through JNI.
-keep,allowoptimization class app.hitomi.core.lib.image.Image1 { <init>(long,int,int,int); }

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
