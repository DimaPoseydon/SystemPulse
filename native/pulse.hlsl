RWStructuredBuffer<float4> outputData : register(u0);
[numthreads(128,1,1)]
void main(uint3 id : SV_DispatchThreadID) {
    float t = (id.x + 1.0f) / 131072.0f;
    float4 a = t + float4(.04,.11,.21,.23);
    float4 b = t + float4(.10,.19,.28,.31);
    float4 c = t + float4(.07,.17,.27,.39);
    float4 d = t + float4(.02,.09,.18,.33);
    [loop] for (uint j=0; j<256; j++) {
        a = mad(a*a, -1.9375f, .9997f);
        b = mad(b*b, -1.9231f, .9993f);
        c = mad(c*c, -1.9567f, .9991f);
        d = mad(d*d, -1.9123f, .9999f);
    }
    outputData[id.x] = a+b+c+d;
}
