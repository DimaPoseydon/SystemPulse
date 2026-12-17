#include "devices.hpp"
#include <setupapi.h>
#include <cfgmgr32.h>
#include <initguid.h>
#include <devguid.h>

namespace pulse {
static Group category(const GUID& g,const wstring& type) {
    if(g==GUID_DEVCLASS_PROCESSOR) return Processors;
    if(g==GUID_DEVCLASS_DISPLAY || g==GUID_DEVCLASS_MONITOR) return Graphics;
    if(g==GUID_DEVCLASS_DISKDRIVE || g==GUID_DEVCLASS_HDC || g==GUID_DEVCLASS_VOLUME ||
       g==GUID_DEVCLASS_SCSIADAPTER || g==GUID_DEVCLASS_CDROM) return Storage;
    if(g==GUID_DEVCLASS_NET || g==GUID_DEVCLASS_BLUETOOTH) return Network;
    if(g==GUID_DEVCLASS_MEDIA || g==GUID_DEVCLASS_CAMERA || g==GUID_DEVCLASS_IMAGE ||
       type==L"AudioEndpoint") return Media;
    if(g==GUID_DEVCLASS_MOUSE || g==GUID_DEVCLASS_HIDCLASS || g==GUID_DEVCLASS_KEYBOARD ||
       g==GUID_DEVCLASS_USB || g==GUID_DEVCLASS_PORTS || g==GUID_DEVCLASS_PRINTER || type==L"USBDevice") return Input;
    if(g==GUID_DEVCLASS_SYSTEM || g==GUID_DEVCLASS_FIRMWARE || g==GUID_DEVCLASS_SENSOR ||
       type==L"SoftwareComponent" || type==L"Battery") return System;
    return Other;
}
std::vector<Device> devices() {
    HDEVINFO set=SetupDiGetClassDevsW(nullptr,nullptr,nullptr,DIGCF_ALLCLASSES|DIGCF_PRESENT);
    if(set==INVALID_HANDLE_VALUE) throw std::runtime_error("SetupDiGetClassDevs");
    struct Cleanup {
        HDEVINFO handle;
        ~Cleanup(){ SetupDiDestroyDeviceInfoList(handle); }
    } cleanup{set};
    std::vector<Device> result;
    SP_DEVINFO_DATA info{};
    info.cbSize=sizeof(info);
    for(DWORD i=0;SetupDiEnumDeviceInfo(set,i,&info);++i) {
        Device d;
        auto property=[&](DWORD id)->wstring{
            wchar_t value[2048]{};
            DWORD type=0;
            if(SetupDiGetDeviceRegistryPropertyW(set,&info,id,&type,(BYTE*)value,sizeof(value)-2,nullptr) &&
               (type==REG_SZ || type==REG_MULTI_SZ)) return value;
            return {};
        };
        d.name=property(SPDRP_FRIENDLYNAME);
        if(d.name.empty()) d.name=property(SPDRP_DEVICEDESC);
        if(d.name.empty()) d.name=property(SPDRP_HARDWAREID);
        if(d.name.empty()) d.name=L"Неизвестное устройство";
        d.maker=property(SPDRP_MFG);
        d.type=property(SPDRP_CLASS);
        d.group=category(info.ClassGuid,d.type);
        wchar_t value[1024]{};
        if(SetupDiGetClassDescriptionW(&info.ClassGuid,value,1024,nullptr) && *value) d.type=value;
        d.location=property(SPDRP_LOCATION_INFORMATION);
        if(SetupDiGetDeviceInstanceIdW(set,&info,value,1024,nullptr)) d.instance=value;
        ULONG flags=0,error=0;
        if(CM_Get_DevNode_Status(&flags,&error,info.DevInst,0)==CR_SUCCESS)
            d.problem=(flags&DN_HAS_PROBLEM)?int(error):0;
        HKEY key=SetupDiOpenDevRegKey(set,&info,DICS_FLAG_GLOBAL,0,DIREG_DRV,KEY_QUERY_VALUE);
        if(key!=INVALID_HANDLE_VALUE) {
            DWORD bytes=sizeof(value);
            if(RegGetValueW(key,nullptr,L"DriverVersion",RRF_RT_REG_SZ,nullptr,value,&bytes)==ERROR_SUCCESS)
                d.driver=value;
            RegCloseKey(key);
        }
        result.push_back(std::move(d));
    }
    if(GetLastError()!=ERROR_NO_MORE_ITEMS) throw std::runtime_error("SetupDiEnumDeviceInfo");
    std::stable_sort(result.begin(),result.end(),[](auto& a,auto& b){
        return a.group==b.group ? a.name<b.name : a.group<b.group;
    });
    return result;
}
} // namespace pulse
