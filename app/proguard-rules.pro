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

# SFTP (JSch), Compactação (zip4j, commons-compress, junrar, xz) e Media3
-keep class com.jcraft.jsch.** { *; }
-keep class net.lingala.zip4j.** { *; }
-keep class com.github.junrar.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.apache.commons.compress.**
-dontwarn com.github.junrar.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.**
-dontwarn javax.naming.**
-dontwarn java.lang.instrument.**
-dontwarn java.awt.**
