# Lumina release rules. Media3 and AndroidX ship their own consumer rules.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
