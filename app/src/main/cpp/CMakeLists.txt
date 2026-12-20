cmake_minimum_required(VERSION 3.22.1)
project(a0python C)

# PYTHON_ROOT is the build's unpacked python.org packages, one folder per ABI (app/build.gradle.kts, unpackPython).
set(PYTHON_PREFIX ${PYTHON_ROOT}/${ANDROID_ABI}/prefix)

add_library(a0python SHARED a0python.c)
target_include_directories(a0python PRIVATE ${PYTHON_PREFIX}/include/python3.14)
target_link_directories(a0python PRIVATE ${PYTHON_PREFIX}/lib)
target_link_libraries(a0python python3.14)
