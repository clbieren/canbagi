# CanBağı R8/ProGuard kuralları
# :protocol ve :core ikili sözleşme modelleri ve kodekleri R8 küçültmesinde korunur
-keep class com.canbagi.protocol.** { *; }
-keep class com.canbagi.core.** { *; }
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**
