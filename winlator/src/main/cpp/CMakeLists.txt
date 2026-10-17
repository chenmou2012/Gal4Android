cmake_minimum_required(VERSION 3.22.1)

# Gal4Android：rootfs 和原生代码里的数据目录随宿主 App 的包名变化，由 Gradle 传入（见 winlator/build.gradle.kts）。
if(NOT G4A_APP_PACKAGE)
    message(FATAL_ERROR "G4A_APP_PACKAGE is not set")
endif()
add_compile_definitions(APP_DATA_DIR="/data/data/${G4A_APP_PACKAGE}")

add_subdirectory(winlator)
add_subdirectory(vortekrenderer)
add_subdirectory(virglrenderer)
add_subdirectory(midihandler)
add_subdirectory(libadrenotools)
add_subdirectory(gladiorenderer)