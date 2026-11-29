cmake_minimum_required(VERSION 3.22.1)
project("studiochain_dsp" LANGUAGES CXX)

add_library(
    studiochain_dsp
    SHARED
    studiochain_dsp.cpp
    jni_bridge.cpp
)

find_library(log-lib log)

target_link_options(
    studiochain_dsp
    PRIVATE
    "-Wl,-z,max-page-size=16384"
)

target_link_libraries(
    studiochain_dsp
    ${log-lib}
)
