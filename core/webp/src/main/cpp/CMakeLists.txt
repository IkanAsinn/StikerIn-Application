cmake_minimum_required(VERSION 3.22)
project(stikerin_webp C)

# Only the libraries are needed: no command-line tools, extras or JS build.
set(WEBP_BUILD_ANIM_UTILS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_CWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_DWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_GIF2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_IMG2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_VWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPINFO OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPMUX OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_EXTRAS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_LIBWEBPMUX ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../libwebp libwebp EXCLUDE_FROM_ALL)

add_library(stikerin_webp SHARED anim_encoder.c jni_anim_encoder.c)
target_link_libraries(stikerin_webp PRIVATE libwebpmux webp jnigraphics)
# 16 KB pages (required on newer Android devices).
target_link_options(stikerin_webp PRIVATE "-Wl,-z,max-page-size=16384")
