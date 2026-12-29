#ifndef OPENAI_COMPAT_HPP
#define OPENAI_COMPAT_HPP

#include <algorithm>
#include <cctype>
#include <chrono>
#include <ctime>
#include <map>
#include <set>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#include "ImageCodec.hpp"
#include <functional>
#include <memory>
#include <limits>
#include "httplib.h"
#include "json.hpp"

struct OpenAiHttpError : public std::runtime_error {
  int status;
  std::string type;
  std::string param;

  OpenAiHttpError(int s, std::string message,
                  std::string error_type = "invalid_request_error",
                  std::string error_param = "")
      : std::runtime_error(std::move(message)),
        status(s),
        type(std::move(error_type)),
        param(std::move(error_param)) {}
};

struct OpenAiRouteOptions {
  bool fixed_canvas = false;
  bool supports_img2img = false;
  std::string api_key;
  std::string active_model;
  bool supports_references = false;
};

struct OpenAiPreparedRequest {
  std::vector<nlohmann::json> items;
};

inline void setOpenAiError(httplib::Response &res, int status,
                           const std::string &message, const std::string &type,
                           const std::string &param = "") {
  nlohmann::json param_value = nullptr;
  if (!param.empty()) {
    param_value = param;
  }
  nlohmann::json code = nullptr;
  if (status == 401) code = "invalid_api_key";
  if (status == 404 && param == "model") code = "model_not_found";
  nlohmann::json err = {
      {"error",
       {{"message", message},
        {"type", type},
        {"param", param_value},
        {"code", code}}}};
  res.status = status;
  res.set_content(err.dump(-1, ' ', false, nlohmann::json::error_handler_t::replace), "application/json");
}

inline std::string trimAscii(std::string s) {
  auto is_space = [](unsigned char ch) { return std::isspace(ch) != 0; };
  auto begin = std::find_if_not(s.begin(), s.end(), is_space);
  auto end = std::find_if_not(s.rbegin(), s.rend(), is_space).base();
  if (begin >= end) return "";
  return std::string(begin, end);
}

inline std::string toLowerAscii(std::string s) {
  std::transform(s.begin(), s.end(), s.begin(),
                 [](unsigned char ch) { return std::tolower(ch); });
  return s;
}

inline int gcdPositive(int a, int b) {
  while (b != 0) {
    int t = b;
    b = a % b;
    a = t;
  }
  return std::max(a, 1);
}

inline std::string makeAspectRatioString(int width, int height) {
  int d = gcdPositive(width, height);
  return std::to_string(width / d) + ":" + std::to_string(height / d);
}

inline void requireOpenAiAuthorization(const httplib::Request &req,
                                       const OpenAiRouteOptions &opts) {
  if (opts.api_key.empty()) return;
  if (!req.has_header("Authorization")) {
    throw OpenAiHttpError(401, "Missing Authorization: Bearer <key> header",
                          "authentication_error");
  }

  std::string auth = trimAscii(req.get_header_value("Authorization"));
  if (auth.size() <= 7 ||
      toLowerAscii(auth.substr(0, 7)) != std::string("bearer ")) {
    throw OpenAiHttpError(401, "Invalid Authorization header",
                          "authentication_error");
  }

  std::string token = auth.substr(7);
  if (token != opts.api_key) {
    throw OpenAiHttpError(401, "Invalid API key", "authentication_error");
  }
}

inline bool matchesOpenAiModel(const std::string &model,
                               const OpenAiRouteOptions &opts) {
  static const std::set<std::string> aliases = {
      "default", "local-dream", "dall-e-2", "dall-e-3", "chatgpt-image-latest",
      "gpt-image-1", "gpt-image-1-mini", "gpt-image-1.5", "gpt-image-2",
      "gpt-image-2-2026-04-21", "gpt-image-2.5-sunburst", "gpt-image-2.5-flare",
      "gpt-image-2.6-sunburst", "gpt-image-2.6-flare"};
  return model == opts.active_model || aliases.count(model);
}

inline void validateKnownFields(const nlohmann::json &json,
                                const std::set<std::string> &allowed) {
  for (auto it = json.begin(); it != json.end(); ++it) {
    if (allowed.count(it.key()) != 0) continue;
    throw OpenAiHttpError(400, "Unsupported field '" + it.key() + "'",
                          "invalid_request_error", it.key());
  }
}

inline int parseStrictPositiveIntString(const std::string &value,
                                        const std::string &field_name) {
  try {
    std::string trimmed = trimAscii(value);
    size_t idx = 0;
    int parsed = std::stoi(trimmed, &idx);
    if (idx != trimmed.size() || parsed <= 0) throw std::invalid_argument("");
    return parsed;
  } catch (...) {
    throw OpenAiHttpError(400, "Invalid '" + field_name + "' value",
                          "invalid_request_error", field_name);
  }
}

inline long long parseLongLongString(const std::string &value,
                                     const std::string &field_name) {
  try {
    std::string trimmed = trimAscii(value);
    size_t idx = 0;
    long long parsed = std::stoll(trimmed, &idx);
    if (idx != trimmed.size() || parsed < 0) throw std::invalid_argument("");
    return parsed;
  } catch (...) {
    throw OpenAiHttpError(400, "Invalid '" + field_name + "' value",
                          "invalid_request_error", field_name);
  }
}

inline double parseDoubleString(const std::string &value,
                                const std::string &field_name) {
  try {
    std::string trimmed = trimAscii(value);
    size_t idx = 0;
    double parsed = std::stod(trimmed, &idx);
    if (idx != trimmed.size()) throw std::invalid_argument("");
    return parsed;
  } catch (...) {
    throw OpenAiHttpError(400, "Invalid '" + field_name + "' value",
                          "invalid_request_error", field_name);
  }
}

inline bool parseBoolString(const std::string &value,
                            const std::string &field_name) {
  std::string trimmed = toLowerAscii(trimAscii(value));
  if (trimmed == "true" || trimmed == "1") return true;
  if (trimmed == "false" || trimmed == "0") return false;
  throw OpenAiHttpError(400, "Invalid '" + field_name + "' value",
                        "invalid_request_error", field_name);
}

inline void applySizeField(const std::string &size,
                           const OpenAiRouteOptions &opts,
                           nlohmann::json &internal_json) {
  std::string trimmed = trimAscii(size);
  if (trimmed == "auto") return;
  auto x_pos = trimmed.find('x');
  if (x_pos == std::string::npos) x_pos = trimmed.find('X');
  if (x_pos == std::string::npos || x_pos == 0 || x_pos + 1 >= trimmed.size()) {
    throw OpenAiHttpError(400, "Invalid 'size' value; expected WIDTHxHEIGHT",
                          "invalid_request_error", "size");
  }

  int width = parseStrictPositiveIntString(trimmed.substr(0, x_pos), "size");
  int height =
      parseStrictPositiveIntString(trimmed.substr(x_pos + 1), "size");
  if (width > 8192 || height > 8192)
    throw OpenAiHttpError(400, "Image side exceeds 8192 pixels",
                          "invalid_request_error", "size");
  if (width % 8 != 0 || height % 8 != 0) {
    throw OpenAiHttpError(400, "Image size must be a multiple of 8",
                          "invalid_request_error", "size");
  }

  if (opts.fixed_canvas) {
    if (width != height) {
      internal_json["aspect_ratio"] = makeAspectRatioString(width, height);
    }
  } else {
    internal_json["width"] = width;
    internal_json["height"] = height;
  }
}

inline int parseImageCount(const nlohmann::json &json) {
  if (!json.contains("n")) return 1;
  const auto &n = json.at("n");
  if (!n.is_number_integer() || n < 1 || n > 10)
    throw OpenAiHttpError(400, "Expected an integer between 1 and 10",
                          "invalid_request_error", "n");
  return n.get<int>();
}

inline nlohmann::json buildInternalGenerationJson(
    const nlohmann::json &json, const OpenAiRouteOptions &opts) {
  if (!json.is_object()) {
    throw OpenAiHttpError(400, "Request body must be a JSON object",
                          "invalid_request_error");
  }

  static const std::set<std::string> kAllowedFields = {
      "prompt",         "model",        "n",
      "size",           "response_format",
      "user",           "negative_prompt",
      "seed",           "steps",        "cfg",
      "scheduler",      "use_opencl",   "denoise_strength",
      "show_diffusion_process",         "show_diffusion_stride",
      "aspect_ratio", "output_format", "output_compression", "quality",
      "background", "moderation", "stream", "partial_images", "style",
      "input_fidelity", "safety_identifier", "store"};
  validateKnownFields(json, kAllowedFields);
  if (json.contains("model") &&
      (!json["model"].is_string() || !matchesOpenAiModel(json["model"], opts)))
    throw OpenAiHttpError(404, "Model not found", "invalid_request_error", "model");

  // Local pipelines do not expose cloud quality tiers or style presets.
  auto check = [&](const char *key, const nlohmann::json &values) {
    if (json.contains(key) &&
        std::find(values.begin(), values.end(), json[key]) == values.end())
      throw OpenAiHttpError(400, std::string("Unsupported value for ") + key,
                            "invalid_request_error", key);
  };
  check("quality", {"auto", "low", "medium", "high", "standard", "hd"});
  check("style", {"vivid", "natural"});
  check("background", {"auto", "opaque"});
  check("moderation", {"auto"});
  check("input_fidelity", {"low", "high"});
  check("store", {false});
  check("stream", {false});
  check("partial_images", {0});
  check("output_format", {"png", "jpeg"});
  if (!json.contains("prompt") || !json["prompt"].is_string() ||
      trimAscii(json["prompt"]).empty())
    throw OpenAiHttpError(400, "Expected a non-empty prompt",
                          "invalid_request_error", "prompt");

  std::string prompt = json.value("prompt", std::string());
  std::string response_format = json.value("response_format", "b64_json");
  if (response_format != "b64_json") {
    throw OpenAiHttpError(400, "Only response_format='b64_json' is supported",
                          "invalid_request_error", "response_format");
  }

  nlohmann::json internal_json = {{"prompt", prompt},
                                  {"output_format", json.value("output_format", "png")},
                                  {"show_diffusion_process", false}};
  if (json.contains("output_compression")) {
    const auto &quality = json["output_compression"];
    if (internal_json["output_format"] != "jpeg" ||
        !quality.is_number_integer() || quality < 0 || quality > 100)
      throw OpenAiHttpError(400, "Expected JPEG compression from 0 to 100",
                            "invalid_request_error", "output_compression");
    internal_json["output_compression"] = std::max(1, quality.get<int>());
  }
  if (json.contains("negative_prompt")) {
    internal_json["negative_prompt"] = json["negative_prompt"];
  }
  if (json.contains("steps")) internal_json["steps"] = json["steps"];
  if (json.contains("cfg")) internal_json["cfg"] = json["cfg"];
  if (json.contains("scheduler"))
    internal_json["scheduler"] = json["scheduler"];
  if (json.contains("use_opencl"))
    internal_json["use_opencl"] = json["use_opencl"];
  if (json.contains("denoise_strength"))
    internal_json["denoise_strength"] = json["denoise_strength"];
  if (json.contains("show_diffusion_stride"))
    internal_json["show_diffusion_stride"] = json["show_diffusion_stride"];
  if (json.contains("aspect_ratio") && !json.contains("size")) {
    internal_json["aspect_ratio"] = json["aspect_ratio"];
  }
  if (json.contains("size")) {
    applySizeField(json["size"].get<std::string>(), opts, internal_json);
  }
  return internal_json;
}

inline OpenAiPreparedRequest parseOpenAiGenerationRequest(
    nlohmann::json json, const OpenAiRouteOptions &opts) {
  if (json.is_object()) {
    for (auto it = json.begin(); it != json.end();) {
      if (it->is_null()) it = json.erase(it);
      else ++it;
    }
  }
  int count = parseImageCount(json);
  nlohmann::json internal_base = buildInternalGenerationJson(json, opts);

  bool has_seed = json.contains("seed");
  long long base_seed = static_cast<long long>(
      std::chrono::high_resolution_clock::now().time_since_epoch().count());
  if (has_seed) {
    if (!json["seed"].is_number_integer() || json["seed"] < 0 ||
        json["seed"] > std::numeric_limits<long long>::max() - (count - 1)) {
      throw OpenAiHttpError(400, "Invalid 'seed' value",
                            "invalid_request_error", "seed");
    }
    base_seed = json["seed"].get<long long>();
  }

  OpenAiPreparedRequest prepared;
  prepared.items.reserve(count);
  for (int i = 0; i < count; ++i) {
    auto item = internal_base;
    item["seed"] = base_seed + i;
    prepared.items.push_back(std::move(item));
  }
  return prepared;
}

inline nlohmann::json multipartFieldsToJson(
    const std::map<std::string, std::string> &fields) {
  nlohmann::json json = nlohmann::json::object();
  for (const auto &[key, value] : fields) {
    if (key == "partial_images" || key == "output_compression") {
      json[key] = parseLongLongString(value, key);
    } else if (key == "n" || key == "steps" || key == "show_diffusion_stride") {
      json[key] = parseStrictPositiveIntString(value, key);
    } else if (key == "seed") {
      json[key] = parseLongLongString(value, key);
    } else if (key == "cfg" || key == "denoise_strength") {
      json[key] = parseDoubleString(value, key);
    } else if (key == "stream" || key == "store" || key == "use_opencl" ||
               key == "show_diffusion_process") {
      json[key] = parseBoolString(value, key);
    } else {
      json[key] = value;
    }
  }
  return json;
}

inline std::string openAiDataImage(const nlohmann::json &image,
                                   const std::string &field) {
  if (image.is_object() && image.contains("image_url") &&
      !image.contains("file_id") && image["image_url"].is_string()) {
    const auto &url = image["image_url"].get_ref<const std::string &>();
    auto pos = url.find(";base64,");
    if (url.rfind("data:image/", 0) == 0 && pos != std::string::npos &&
        pos + 8 < url.size())
      return url.substr(pos + 8);
  }
  throw OpenAiHttpError(400, "Expected a base64 image data URL",
                        "invalid_request_error", field);
}

// OpenAI paints transparent pixels. The native pipeline paints white pixels.
inline std::string openAiMask(const std::string &bytes) {
  int w, h, channels;
  std::unique_ptr<stbi_uc, decltype(&stbi_image_free)> pixels(
      stbi_load_from_memory(reinterpret_cast<const stbi_uc *>(bytes.data()),
                            bytes.size(), &w, &h, &channels, 4),
      stbi_image_free);
  if (!pixels)
    throw OpenAiHttpError(400, "Invalid mask image", "invalid_request_error",
                          "mask");
  if (channels != 2 && channels != 4)
    return base64_encode(bytes);  // Legacy grayscale/RGB mask.
  std::vector<uint8_t> gray(static_cast<size_t>(w) * h);
  for (size_t i = 0; i < gray.size(); ++i)
    gray[i] = 255 - pixels.get()[4 * i + 3];
  auto png = encodePNG(gray, w, h, 1);
  return base64_encode(std::string(png.begin(), png.end()));
}

inline OpenAiPreparedRequest parseOpenAiEditRequest(
    const httplib::Request &req, const OpenAiRouteOptions &opts) {
  if (!opts.supports_img2img)
    throw OpenAiHttpError(400, "Image editing is disabled on this backend",
                          "invalid_request_error", "image");

  nlohmann::json json;
  std::vector<std::string> images;
  std::string mask;
  if (req.is_multipart_form_data()) {
    // cpp-httplib places both text and file parts in this multimap.
    std::map<std::string, std::string> fields;
    for (const auto &[name, part] : req.files) {
      if (name == "image" || name == "image[]") {
        if (part.content.empty() || images.size() >= 16)
          throw OpenAiHttpError(400, "Expected 1 to 16 non-empty images",
                                "invalid_request_error", "image");
        images.push_back(base64_encode(part.content));
      } else if (name == "mask" && mask.empty()) {
        mask = openAiMask(part.content);
      } else if (!part.filename.empty() ||
                 !fields.emplace(name, part.content).second) {
        throw OpenAiHttpError(400, "Unexpected multipart field",
                              "invalid_request_error", name);
      }
    }
    json = multipartFieldsToJson(fields);
  } else {
    json = nlohmann::json::parse(req.body);
    if (!json.is_object() || !json.contains("images") ||
        !json["images"].is_array() || json["images"].size() > 16)
      throw OpenAiHttpError(400, "Expected an array of 1 to 16 images",
                            "invalid_request_error", "images");
    for (const auto &entry : json["images"])
      images.push_back(openAiDataImage(entry, "images"));
    json.erase("images");
    if (json.contains("mask") && !json["mask"].is_null()) {
      auto data = openAiDataImage(json["mask"], "mask");
      if (data.size() % 4)
        throw OpenAiHttpError(400, "Invalid mask data", "invalid_request_error", "mask");
      mask = openAiMask(base64_decode(data));
      json.erase("mask");
    }
  }

  if (images.empty())
    throw OpenAiHttpError(400, "Missing image", "invalid_request_error", "image");
  if (images.size() > 1 && !opts.supports_references)
    throw OpenAiHttpError(400, "This model accepts only one input image",
                          "invalid_request_error", "image");

  auto prepared = parseOpenAiGenerationRequest(std::move(json), opts);
  auto base = std::move(images.front());
  images.erase(images.begin());
  for (auto &item : prepared.items) {
    item["image"] = base;
    if (!images.empty()) item["reference_images"] = images;
    if (!mask.empty()) item["mask"] = mask;
  }
  return prepared;
}

inline nlohmann::json buildOpenAiImagesResponse(
    const std::vector<std::string> &images_b64, const std::string &model,
    const std::string &format, int width, int height) {
  nlohmann::json data = nlohmann::json::array();
  for (const auto &image : images_b64) {
    data.push_back({{"b64_json", image}});
  }
  return {{"created", static_cast<long long>(std::time(nullptr))},
          {"model", model}, {"output_format", format}, {"background", "opaque"},
          {"size", std::to_string(width) + "x" + std::to_string(height)},
          {"data", std::move(data)}};
}

using OpenAiHandler = std::function<void(const OpenAiPreparedRequest &,
                                         httplib::Response &)>;

inline void registerOpenAiRoutes(httplib::Server &server, OpenAiRouteOptions opts,
                                 OpenAiHandler generate) {
  if (opts.active_model.empty()) opts.active_model = "local-dream";
  auto handler = [opts, generate](const httplib::Request &req,
                                  httplib::Response &res) {
    try {
      requireOpenAiAuthorization(req, opts);
      if (req.method == "GET") {
        bool list = req.path == "/v1/models";
        std::string id = list ? opts.active_model : req.matches[1].str();
        if (!matchesOpenAiModel(id, opts))
          throw OpenAiHttpError(404, "Model not found", "invalid_request_error",
                                "model");
        nlohmann::json model = {{"id", id}, {"object", "model"},
                                {"created", 0}, {"owned_by", "local-dream"}};
        if (list)
          model = {{"object", "list"}, {"data", nlohmann::json::array({model})}};
        res.set_content(model.dump(), "application/json");
        return;
      }
      auto prepared = req.path == "/v1/images/edits"
                          ? parseOpenAiEditRequest(req, opts)
                          : parseOpenAiGenerationRequest(
                                nlohmann::json::parse(req.body), opts);
      generate(prepared, res);
    } catch (const OpenAiHttpError &e) {
      setOpenAiError(res, e.status, e.what(), e.type, e.param);
    } catch (const nlohmann::json::exception &e) {
      setOpenAiError(res, 400, e.what(), "invalid_request_error");
    } catch (const std::invalid_argument &e) {
      setOpenAiError(res, 400, e.what(), "invalid_request_error");
    } catch (const std::exception &e) {
      setOpenAiError(res, 500, e.what(), "server_error");
    }
  };
  server.Get("/v1/models", handler);
  server.Get(R"(/v1/models/([^/]+))", handler);
  server.Post("/v1/images/generations", handler);
  server.Post("/v1/images/edits", handler);
}

#endif  // OPENAI_COMPAT_HPP
