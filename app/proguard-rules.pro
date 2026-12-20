# smbj despacha eventos con mbassador (anotaciones + reflexión) y elige algoritmos por nombre.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.**
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.**

# dcerpc (lista las carpetas compartidas) lanza java.rmi.UnmarshalException ante respuestas RPC mal formadas;
# Android no tiene java.rmi. shortcut: en ese caso raro la app cae con NoClassDefFoundError; envolverlo si pasa.
-dontwarn java.rmi.**
-keep class com.rapid7.client.dcerpc.** { *; }
