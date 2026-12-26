cmake_minimum_required(VERSION 3.18)
project(sohel_ice_fishing CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# libicefishing.so  ->  lib/arm64-v8a/libicefishing.so inside the APK
add_library(icefishing SHARED
        src/ice_core.cpp
        src/jni_bridge.cpp)

target_compile_options(icefishing PRIVATE -O2 -Wall -Wextra)
target_link_options(icefishing PRIVATE -s)   # strip symbols -> smaller .so
