# Proguard rules for MiuiX-Files
-keep class top.yukonga.miuix.** { *; }

# SMBJ: eventos por anotação (mbassador) e criptografia do Bouncy Castle
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn javax.el.**
-dontwarn javax.security.auth.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
