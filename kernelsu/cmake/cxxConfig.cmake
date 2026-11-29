add_library(cxx::cxx STATIC IMPORTED)
set_target_properties(cxx::cxx PROPERTIES
  IMPORTED_LOCATION "${CXX_PREFAB}/libs/android.arm64-v8a/libcxx.a"
  INTERFACE_INCLUDE_DIRECTORIES "${CXX_PREFAB}/include")
include("${CXX_PREFAB}/include/prefab/cmake-config.cmake")
