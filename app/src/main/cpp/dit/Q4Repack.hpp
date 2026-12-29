#pragma once

#include <arm_neon.h>
#include <cstdint>
#include <initializer_list>

// GGUF packs columns k and k+16 together. HTP wants adjacent columns
// paired, then transposed. Process eight rows at once, retaining every bit.
template <typename Block>
inline void pack_q4_rows(uint8_t * dst, const Block * src, int64_t stride) {
    uint8x16_t rows[8];
    for (int i = 0; i < 8; ++i) {
        uint8x16_t q = vld1q_u8(src[i * stride].qs);
        uint8x16_t even = vuzp1q_u8(q, q);
        uint8x16_t odd  = vuzp2q_u8(q, q);
        rows[i] = vcombine_u8(vget_low_u8(vsliq_n_u8(even, odd, 4)),
                              vget_low_u8(vsriq_n_u8(odd, even, 4)));
    }
    for (int i = 0; i < 8; i += 2) {
        uint8x16x2_t t = vtrnq_u8(rows[i], rows[i+1]);
        rows[i] = t.val[0];
        rows[i+1] = t.val[1];
    }
    for (int i : {0, 1, 4, 5}) {
        uint16x8x2_t t = vtrnq_u16(vreinterpretq_u16_u8(rows[i]), vreinterpretq_u16_u8(rows[i+2]));
        rows[i] = vreinterpretq_u8_u16(t.val[0]);
        rows[i+2] = vreinterpretq_u8_u16(t.val[1]);
    }
    for (int i = 0; i < 4; ++i) {
        uint32x4x2_t t = vtrnq_u32(vreinterpretq_u32_u8(rows[i]), vreinterpretq_u32_u8(rows[i+4]));
        vst1_u8(dst + 32 * i,       vget_low_u8(vreinterpretq_u8_u32(t.val[0])));
        vst1_u8(dst + 32 * (i+4),   vget_low_u8(vreinterpretq_u8_u32(t.val[1])));
        vst1_u8(dst + 32 * (i+8),   vget_high_u8(vreinterpretq_u8_u32(t.val[0])));
        vst1_u8(dst + 32 * (i+12),  vget_high_u8(vreinterpretq_u8_u32(t.val[1])));
    }
}
