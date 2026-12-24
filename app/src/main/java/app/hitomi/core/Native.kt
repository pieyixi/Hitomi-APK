package app.hitomi.core

import java.io.FileDescriptor

object Native {
    @JvmStatic
    fun initialize() {
        System.loadLibrary("hitomi")
    }

    @JvmStatic
    external fun getFd(fd: FileDescriptor?): Int
}