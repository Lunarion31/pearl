#include <metal_stdlib>
using namespace metal;
struct Screen { float4 pos [[position]]; float2 uv; };
vertex Screen screen(uint id [[vertex_id]]) {
    float2 uv = float2((id << 1) & 2, id & 2);
    return {float4(uv * float2(2,2) + float2(-1,-1),0,1),uv};
}
fragment float4 display(Screen in [[stage_in]],texture2d<float> image [[texture(0)]]) {
    constexpr sampler s(filter::linear,address::clamp_to_edge);
    return float4(image.sample(s,in.uv).rgb,1);
}
