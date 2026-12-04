cmake_minimum_required(VERSION 3.16)
include($ENV{IDF_PATH}/tools/cmake/project.cmake)
set(SILVERTALK_FIRMWARE_VERSION "2.1.2" CACHE STRING "SilverTalk firmware version")
set(PROJECT_VER "${SILVERTALK_FIRMWARE_VERSION}")
project(silvertalk_controller)





