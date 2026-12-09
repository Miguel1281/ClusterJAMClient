# Retrofit/Gson read generic types and wire fields reflectively in release.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault
-keep,allowoptimization,allowobfuscation class com.clusterjam.mobile.features.**.data.remote.dto.**Dto
-keepclassmembers class com.clusterjam.mobile.features.**.data.remote.dto.**Dto { <fields>; }
-keep,allowoptimization,allowobfuscation class com.clusterjam.mobile.core.network.**Dto
-keepclassmembers class com.clusterjam.mobile.core.network.**Dto { <fields>; }
