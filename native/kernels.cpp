#include "devices.hpp"
#include <immintrin.h>
#include <array>
#include <cstring>
#include <memory>
#define API extern "C" __declspec(dllexport)
#include <d3d11.h>
#include <dxgi.h>
#include <wrl/client.h>
#include <cmath>

namespace pulse {
using Microsoft::WRL::ComPtr;
static ComPtr<IDXGIAdapter1> adapter() {
    ComPtr<IDXGIFactory1> factory;
    ComPtr<IDXGIAdapter1> best;
    if(FAILED(CreateDXGIFactory1(IID_PPV_ARGS(&factory)))) return best;
    SIZE_T vram=0;
    for(UINT i=0;;++i) {
        ComPtr<IDXGIAdapter1> current;
        if(FAILED(factory->EnumAdapters1(i,&current))) break;
        DXGI_ADAPTER_DESC1 desc{};
        if(SUCCEEDED(current->GetDesc1(&desc)) && !(desc.Flags&DXGI_ADAPTER_FLAG_SOFTWARE) &&
           (!best || desc.DedicatedVideoMemory>vram)) {
            best=current;
            vram=desc.DedicatedVideoMemory;
        }
    }
    return best;
}
// Keep many independent arithmetic chains in flight. Compare the entire
// output with this thread's first pass, without relying on cross-CPU rounding.
template<size_t N> using Values = std::array<float,N>;
using Output = Values<96>;
__attribute__((noinline,target("avx2,fma")))
static void wide(float seed,Output& out) {
    __m256 x[12];
    const __m256 offsets=_mm256_set_ps(.01f,.02f,.03f,.04f,.05f,.06f,.07f,.08f);
    for(int k=0;k<12;++k) x[k]=_mm256_add_ps(offsets,_mm256_set1_ps(seed+k*.011f));
    const __m256 a=_mm256_set1_ps(-1.9375f),b=_mm256_set1_ps(0.9997f);
    for(unsigned i=0;i<8192;++i) {
        #pragma GCC unroll 12
        for(int k=0;k<12;++k)
            x[k]=_mm256_fmadd_ps(_mm256_mul_ps(x[k],x[k]),a,b);
    }
    for(int k=0;k<12;++k) _mm256_storeu_ps(out.data()+k*8,x[k]);
}
__attribute__((noinline))
static void narrow(float seed,Output& out) {
    const __m128 a=_mm_set1_ps(-1.9375f),b=_mm_set1_ps(.9997f);
    for(int block=0;block<2;++block) {
        __m128 x[12];
        for(int k=0;k<12;++k) x[k]=_mm_add_ps(_mm_set_ps(.01f,.02f,.03f,.04f),_mm_set1_ps(seed+k*.011f+block*.05f));
        for(unsigned i=0;i<4096;++i) {
            #pragma GCC unroll 12
            for(int k=0;k<12;++k)
                x[k]=_mm_add_ps(_mm_mul_ps(_mm_mul_ps(x[k],x[k]),a),b);
        }
        for(int k=0;k<12;++k) _mm_storeu_ps(out.data()+48*block+k*4,x[k]);
    }
}

API int checkFpu(int worker) {
    auto kernel=(__builtin_cpu_supports("avx2") && __builtin_cpu_supports("fma")) ? wide : narrow;
    float seed=.13f+float(worker%256)*.0011f;
    Output ref{},actual{};
    kernel(seed,ref);
    for(int i=0;i<24;++i) {
        kernel(seed,actual);
        if(std::memcmp(actual.data(),ref.data(),sizeof(ref))!=0) return 0;
    }
    for(float x:ref) if(!std::isfinite(x) || std::abs(x)>1.f) return 0;
    return 1;
}

// Only the Java GPU worker owns this context. Each request waits for a bounded
// series of dispatches, so the parent can stop GPU work by closing the pipe.
#include "shader.h"
struct Gpu {
    ComPtr<ID3D11Device> device;
    ComPtr<ID3D11DeviceContext> context;
    ComPtr<ID3D11Buffer> buffer,readback;
    std::array<float,1024> expected{};
    bool initialized=false;
    bool init() {
        auto card=adapter();
        const D3D_FEATURE_LEVEL feature=D3D_FEATURE_LEVEL_11_0;
        if(!card || FAILED(D3D11CreateDevice(card.Get(),D3D_DRIVER_TYPE_UNKNOWN,nullptr,0,&feature,1,
                              D3D11_SDK_VERSION,&device,nullptr,&context))) {
            return false;
        }
        ComPtr<ID3D11ComputeShader> program;
        if(FAILED(device->CreateComputeShader(pulseShader,sizeof(pulseShader),nullptr,&program))) {
            return false;
        }
        D3D11_BUFFER_DESC desc{};
        desc.ByteWidth=65536*16;
        desc.BindFlags=D3D11_BIND_UNORDERED_ACCESS;
        desc.MiscFlags=D3D11_RESOURCE_MISC_BUFFER_STRUCTURED;
        desc.StructureByteStride=16;
        ComPtr<ID3D11UnorderedAccessView> view;
        D3D11_UNORDERED_ACCESS_VIEW_DESC target{};
        target.ViewDimension=D3D11_UAV_DIMENSION_BUFFER;
        target.Buffer.NumElements=65536;
        if(FAILED(device->CreateBuffer(&desc,nullptr,&buffer)) ||
           FAILED(device->CreateUnorderedAccessView(buffer.Get(),&target,&view))) {
            return false;
        }
        context->CSSetShader(program.Get(),nullptr,0);
        context->CSSetUnorderedAccessViews(0,1,view.GetAddressOf(),nullptr);
        D3D11_BUFFER_DESC staging{};
        staging.ByteWidth=sizeof(expected);
        staging.Usage=D3D11_USAGE_STAGING;
        staging.CPUAccessFlags=D3D11_CPU_ACCESS_READ;
        return SUCCEEDED(device->CreateBuffer(&staging,nullptr,&readback));
    }
    bool batch() {
        for(int i=0;i<8;i++) context->Dispatch(512,1,1);
        D3D11_BOX box{0,0,0,sizeof(expected),1,1};
        context->CopySubresourceRegion(readback.Get(),0,0,0,0,buffer.Get(),0,&box);
        D3D11_MAPPED_SUBRESOURCE view{};
        if(FAILED(context->Map(readback.Get(),0,D3D11_MAP_READ,0,&view))) return false;
        bool valid=true;
        if(!initialized) {
            std::memcpy(expected.data(),view.pData,sizeof(expected));
            for(float x:expected) if(!std::isfinite(x) || std::abs(x)>4.001f) valid=false;
            valid=valid && expected.front()!=expected.back();
            initialized=true;
        } else valid=std::memcmp(expected.data(),view.pData,sizeof(expected))==0;
        context->Unmap(readback.Get(),0);
        return valid;
    }
};
API Gpu* openGpu() {
    try {
        auto g=std::make_unique<Gpu>();
        return g->init()?g.release():nullptr;
    } catch(...) {return nullptr;}
}
API int checkGpu(Gpu* gpu) { return gpu && gpu->batch(); }
API void closeGpu(Gpu* gpu) { delete gpu; }

using Sink=void (*)(int,const wchar_t*,const wchar_t*,const wchar_t*,const wchar_t*,const wchar_t*,const wchar_t*,int);
API int enumerateDevices(Sink sink) {
    try {
        for(auto& d: devices())
            sink(d.group,d.name.c_str(),d.maker.c_str(),d.type.c_str(),d.driver.c_str(),
                 d.location.c_str(),d.instance.c_str(),d.problem);
        return 1;
    } catch(...) {return 0;}
}
} // namespace pulse
