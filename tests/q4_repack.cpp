#include "Q4Repack.hpp"
#include <array>
#include <cstdio>
#include <random>
#include <vector>

struct Block {
  uint16_t scale;
  uint8_t qs[16];
};

int main() {
  std::mt19937 random(113);
  for (int stride : {1, 3, 80, 120, 320}) {
    std::vector<Block> weights(32 * stride);
    for (auto &block : weights)
      for (auto &q : block.qs) q = random();
    for (int k = 0; k < stride; ++k) {
      std::array<uint8_t, 512> tile{};
      for (int row = 0; row < 32; row += 8)
        pack_q4_rows(tile.data() + row, &weights[row * stride + k], stride);
      // Independently read each nibble from GGUF and its HTP location.
      for (int row = 0; row < 32; ++row) {
        for (int col = 0; col < 32; ++col) {
          auto src = weights[row * stride + k].qs[col % 16];
          auto dst = tile[(col / 2) * 32 + row];
          if (((src >> (4 * (col / 16))) & 15) != ((dst >> (4 * (col % 2))) & 15))
            return 1;
        }
      }
    }
  }
  puts("Q4_0 NEON tiles match GGUF values");
}
