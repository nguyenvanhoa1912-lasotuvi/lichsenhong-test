# Cầu nối WebView: giữ nguyên tên các hàm JS gọi qua window.LSHNative
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
# Giữ số dòng để báo lỗi đọc được (Play dùng mapping trong AAB)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
