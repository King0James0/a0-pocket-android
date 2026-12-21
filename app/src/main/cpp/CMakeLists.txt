cmake_minimum_required(VERSION 3.22.1)
project(a0python C)

# PYTHON_ROOT is the build's unpacked python.org packages, one folder per ABI (app/build.gradle.kts, unpackPython).
set(PYTHON_PREFIX ${PYTHON_ROOT}/${ANDROID_ABI}/prefix)

add_library(a0python SHARED a0python.c)
target_include_directories(a0python PRIVATE ${PYTHON_PREFIX}/include/python3.14)
target_link_directories(a0python PRIVATE ${PYTHON_PREFIX}/lib)
target_link_libraries(a0python python3.14)

# python3 for A0 Lite's shell (a0py.c): a program, named like a library so the APK packer puts it with them
add_executable(a0py a0py.c)
set_target_properties(a0py PROPERTIES OUTPUT_NAME liba0py.so RUNTIME_OUTPUT_DIRECTORY ${CMAKE_LIBRARY_OUTPUT_DIRECTORY})
target_include_directories(a0py PRIVATE ${PYTHON_PREFIX}/include/python3.14)
target_link_directories(a0py PRIVATE ${PYTHON_PREFIX}/lib)
target_link_libraries(a0py python3.14)
