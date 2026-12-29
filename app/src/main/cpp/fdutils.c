#include <jni.h>

JNIEXPORT jint JNICALL
Java_app_hitomi_core_Native_getFd(JNIEnv *env, jclass clazz, jobject fileDescriptor) {
    if (fileDescriptor == NULL) {
        return -1;
    }
    jint fd = -1;
    jclass fdClass = (*env)->FindClass(env, "java/io/FileDescriptor");
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return -1;
    }

    if (fdClass != NULL) {
        jfieldID fdClassDescriptorFieldID = (*env)->GetFieldID(env, fdClass, "descriptor", "I");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        } else if (fdClassDescriptorFieldID != NULL) {
            fd = (*env)->GetIntField(env, fileDescriptor, fdClassDescriptorFieldID);
        }
        (*env)->DeleteLocalRef(env, fdClass);
    }

    return fd;
}
