# smbj despacha eventos con mbassador (anotaciones + reflexión) y elige algoritmos por nombre.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.**
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.**
