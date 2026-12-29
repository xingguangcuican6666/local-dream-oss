#pragma once

#include <chrono>
#include <deque>
#include <fstream>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include "httplib.h"

// A download URL is itself a short-lived credential. Never include the API
// key or derive the download origin from an untrusted Host header.
inline std::string openAiRandomId() {
  unsigned char bytes[24];
  if (!std::ifstream("/dev/urandom", std::ios::binary)
           .read(reinterpret_cast<char *>(bytes), sizeof(bytes)))
    throw std::runtime_error("Unable to allocate an image identifier");
  static constexpr char hex[] = "0123456789abcdef";
  std::string id;
  for (auto b : bytes) {
    id += hex[b >> 4];
    id += hex[b & 15];
  }
  return id;
}

inline std::string openAiOrigin(const httplib::Request &req) {
  auto addr = req.local_addr;
  if (addr.find(':') != std::string::npos) addr = "[" + addr + "]";
  return "http://" + addr + ":" + std::to_string(req.local_port);
}

class OpenAiImageStore {
  using Clock = std::chrono::steady_clock;
  struct Entry {
    std::string path, bytes, mime;
    Clock::time_point expires;
  };
  std::mutex mutex_;
  std::deque<Entry> entries_;
  size_t used_ = 0;
  static constexpr size_t limit = 64 * 1024 * 1024;

  void prune(size_t incoming, size_t count) {
    while (!entries_.empty() && (entries_.front().expires <= Clock::now() ||
           used_ + incoming > limit || entries_.size() + count > 64)) {
      used_ -= entries_.front().bytes.size();
      entries_.pop_front();
    }
  }

 public:
  // Publish a batch together so the first image cannot expire or be
  // evicted while a slow device is still generating the remaining images.
  struct Batch {
    std::vector<Entry> entries;
    size_t size = 0;

    std::string add(std::string bytes, const std::string &format) {
      if (bytes.empty() || bytes.size() > limit - size || entries.size() >= 64)
        throw std::runtime_error("Batch exceeds local URL storage capacity");
      auto path = "/v1/images/files/" + openAiRandomId();
      size += bytes.size();
      entries.push_back({path, std::move(bytes), "image/" + format, {}});
      return path;
    }
  };

  void publish(Batch batch) {
    std::lock_guard<std::mutex> lock(mutex_);
    prune(batch.size, batch.entries.size());
    auto expires = Clock::now() + std::chrono::minutes(10);
    for (auto &entry : batch.entries) {
      entry.expires = expires;
      entries_.push_back(std::move(entry));
      used_ += entries_.back().bytes.size();
    }
  }

  bool get(const std::string &path, httplib::Response &res) {
    std::lock_guard<std::mutex> lock(mutex_);
    prune(0, 0);
    for (const auto &entry : entries_) {
      if (entry.path == path) {
        res.set_header("Cache-Control", "private, no-store");
        res.set_header("X-Content-Type-Options", "nosniff");
        res.set_content(entry.bytes, entry.mime);
        return true;
      }
    }
    return false;
  }
};
