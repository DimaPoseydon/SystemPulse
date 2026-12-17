CXX = x86_64-w64-mingw32-g++
DLL = ../src/main/resources/win32-x86-64/PulseKernels.dll
$(DLL): kernels.cpp devices.cpp devices.hpp shader.h
	$(CXX) -std=c++20 -Wall -Wextra -O3 -static -s -shared -DNOMINMAX -D_WIN32_WINNT=0x0A00 -DUNICODE -D_UNICODE -Wl,--no-insert-timestamp -o $@ kernels.cpp devices.cpp -ld3d11 -ldxgi -lsetupapi -lcfgmgr32 -ladvapi32 -luuid
