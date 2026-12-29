#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <stdexcept>
#include <vector>

#define STB_IMAGE_IMPLEMENTATION
#define STB_IMAGE_WRITE_IMPLEMENTATION

#include "stb_image.h"
#include "stb_image_write.h"

inline std::string base64_encode(const std::string &in) {
  static const auto lookup =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  std::string out;
  out.reserve(in.size());
  unsigned val = 0;
  auto valb = -6;
  for (auto c : in) {
    val = (val << 8) + static_cast<uint8_t>(c);
    valb += 8;
    while (valb >= 0) {
      out.push_back(lookup[(val >> valb) & 0x3F]);
      valb -= 6;
    }
  }
  if (valb > -6) {
    out.push_back(lookup[((val << 8) >> (valb + 8)) & 0x3F]);
  }
  while (out.size() % 4) {
    out.push_back('=');
  }
  return out;
}
inline std::string base64_decode(const std::string &in) {
  static const std::string base64_chars =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  static const auto lookup = [] {
    std::array<int, 256> lookup;
    lookup.fill(-1);
    for (int i = 0; i < 64; i++) {
      lookup[static_cast<unsigned char>(base64_chars[i])] = i;
    }
    return lookup;
  }();

  size_t in_len = in.size();
  if (in_len % 4 != 0) {
    throw std::runtime_error("Invalid base64 length");
  }

  size_t out_len = in_len / 4 * 3;
  if (in_len > 0 && in[in_len - 1] == '=') out_len--;
  if (in_len > 1 && in[in_len - 2] == '=') out_len--;

  std::string out;
  out.reserve(out_len);

  unsigned val = 0;
  int valb = -8;
  for (char c : in) {
    if (c == '=') {
      continue;
    }

    int idx = lookup[static_cast<unsigned char>(c)];
    if (idx == -1) {
      continue;
    }

    val = (val << 6) + idx;
    valb += 6;

    if (valb >= 0) {
      out.push_back(static_cast<char>((val >> valb) & 0xFF));
      valb -= 8;
    }
  }

  return out;
}

// Encodes an interleaved RGB/RGBA byte array into PNG format.
inline std::vector<uint8_t> encodePNG(const std::vector<uint8_t> &image_data,
                                      int width, int height,
                                      int channels = 3) {
  std::vector<uint8_t> png_buffer;

  stbi_write_png_to_func(
      [](void *context, void *data, int size) {
        auto &buffer = *static_cast<std::vector<uint8_t> *>(context);
        buffer.insert(buffer.end(), static_cast<uint8_t *>(data),
                      static_cast<uint8_t *>(data) + size);
      },
      &png_buffer, width, height, channels, image_data.data(), width * channels);

  return png_buffer;
}

// Encodes an interleaved RGB/RGBA byte array into JPEG format. stb ignores
// alpha for four-channel input, while still respecting the RGBA stride.
inline std::vector<uint8_t> encodeJPEG(const std::vector<uint8_t> &image_data,
                                       int width, int height,
                                       int quality = 95, int channels = 3) {
  std::vector<uint8_t> jpeg_buffer;

  stbi_write_jpg_to_func(
      [](void *context, void *data, int size) {
        auto &buffer = *static_cast<std::vector<uint8_t> *>(context);
        buffer.insert(buffer.end(), static_cast<uint8_t *>(data),
                      static_cast<uint8_t *>(data) + size);
      },
      &jpeg_buffer, width, height, channels, image_data.data(), quality);

  return jpeg_buffer;
}

struct GenerationResult {
  std::vector<uint8_t> image_data;
  int width;
  int height;
  int channels;
  int generation_time_ms;
  int first_step_time_ms;
};

// Encodes the final image per the requested wire format and wraps it base64.
inline std::string encodeResultImage(const GenerationResult &result,
                                     const std::string &format, int quality = 95) {
  if (format == "jpeg") {
    auto jpeg = encodeJPEG(result.image_data, result.width, result.height, quality,
                           result.channels);
    return base64_encode(std::string(jpeg.begin(), jpeg.end()));
  }
  if (format == "png") {
    auto png = encodePNG(result.image_data, result.width, result.height,
                         result.channels);
    return base64_encode(std::string(png.begin(), png.end()));
  }
  return base64_encode(
      std::string(result.image_data.begin(), result.image_data.end()));
}
