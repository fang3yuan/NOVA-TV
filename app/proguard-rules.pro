# NOVA TV ProGuard / R8 rules
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.novatv.app.network.tmdb.**$$serializer { *; }
-keepclassmembers class com.novatv.app.network.tmdb.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.network.tmdb.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.novatv.app.network.subtitles.**$$serializer { *; }
-keepclassmembers class com.novatv.app.network.subtitles.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.network.subtitles.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.novatv.app.network.iptv.**$$serializer { *; }
-keepclassmembers class com.novatv.app.network.iptv.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.network.iptv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.novatv.app.network.addons.**$$serializer { *; }
-keepclassmembers class com.novatv.app.network.addons.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.network.addons.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.novatv.app.network.xtream.**$$serializer { *; }
-keepclassmembers class com.novatv.app.network.xtream.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.network.xtream.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.novatv.app.data.model.**$$serializer { *; }
-keepclassmembers class com.novatv.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.novatv.app.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
