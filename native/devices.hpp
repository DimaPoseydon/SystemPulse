#pragma once
#include <windows.h>
#include <vector>
#include <algorithm>
#include <stdexcept>
#include <string>
using std::wstring; using std::to_wstring;
namespace pulse {
enum Group { All, Processors, Graphics, Storage, Network, Media, Input, System, Other, Groups };
struct Device {
    wstring name, maker, type, driver, location, instance;
    Group group=Other;
    int problem=-1;
};
std::vector<Device> devices();
} // namespace pulse
