# ML Kit finds its components by reading ComponentRegistrar class names from the manifest and
# creating them by reflection. The library's own rule keeps the classes but not their no-arg
# constructors, which R8 full mode then strips: the registrar is skipped and
# SubjectSegmentation.getClient() fails with a NullPointerException in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
