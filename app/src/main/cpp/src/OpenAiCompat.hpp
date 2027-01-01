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
#include "OpenAiImageStore.hpp"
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
  nlohmann::json generation_defaults = nlohmann::json::object();
};

struct OpenAiPreparedRequest {
  std::vector<nlohmann::json> items;
  bool stream = false;
  bool urls = false;
  int partial_images = 0;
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
  check("stream", {true, false});
  check("response_format", {"b64_json", "url"});
  if (json.contains("partial_images")) {
    const auto &count = json["partial_images"];
    if (!count.is_number_integer() || count < 0 || count > 3 ||
        (count != 0 && !json.value("stream", false)))
      throw OpenAiHttpError(400, "Use 0 to 3 partial images with streaming",
                            "invalid_request_error", "partial_images");
  }
  if (json.value("stream", false) && json.value("response_format", "") == "url")
    throw OpenAiHttpError(400, "Image stream events require b64_json",
                          "invalid_request_error", "response_format");
  check("output_format", {"png", "jpeg"});
  if (!json.contains("prompt") || !json["prompt"].is_string() ||
      trimAscii(json["prompt"]).empty())
    throw OpenAiHttpError(400, "Expected a non-empty prompt",
                          "invalid_request_error", "prompt");

  std::string prompt = json.value("prompt", std::string());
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
  for (const auto *key : {"steps", "cfg", "denoise_strength", "width", "height"}) {
    if (!internal_json.contains(key) && opts.generation_defaults.contains(key))
      internal_json[key] = opts.generation_defaults.at(key);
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
  prepared.stream = json.value("stream", false);
  prepared.urls = json.value("response_format", "") == "url";
  prepared.partial_images = json.value("partial_images", 0);
  if (prepared.partial_images) {
    internal_base["show_diffusion_process"] = true;
    internal_base["preview_format"] = internal_base["output_format"];
    internal_base["show_diffusion_stride"] =
        std::max(1, internal_base.value("steps", 20) / (prepared.partial_images + 1));
  }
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

// Chat clients use the last user turn as the image instruction. Earlier
// assistant Markdown must not be interpreted as a new prompt or fetched.
inline OpenAiPreparedRequest parseOpenAiChat(nlohmann::json body,
                                             const OpenAiRouteOptions &opts) {
  using Json = nlohmann::json;
  if (!body.is_object() || !body.contains("messages") ||
      !body["messages"].is_array() || body["messages"].empty())
    throw OpenAiHttpError(400, "Expected chat messages", "invalid_request_error",
                          "messages");
  const auto &turn = body["messages"].back();
  if (!turn.is_object() || turn.value("role", "") != "user" ||
      !turn.contains("content"))
    throw OpenAiHttpError(400, "End the conversation with a user message",
                          "invalid_request_error", "messages");

  std::string prompt;
  std::vector<std::string> images;
  const auto &content = turn["content"];
  if (content.is_string()) {
    prompt = content.get<std::string>();
  } else if (content.is_array()) {
    for (const auto &part : content) {
      auto type = part.value("type", "");
      if (type == "text") {
        if (!prompt.empty()) prompt += "\n";
        prompt += part.at("text").get<std::string>();
      } else if (type == "image_url") {
        if (!opts.supports_img2img || images.size() >= 16 ||
            (!images.empty() && !opts.supports_references))
          throw OpenAiHttpError(400, "Unsupported number of input images",
                                "invalid_request_error", "messages");
        images.push_back(openAiDataImage(
            Json{{"image_url", part.at("image_url").at("url")}}, "messages"));
      } else {
        throw OpenAiHttpError(400, "Expected text or image_url content",
                              "invalid_request_error", "messages");
      }
    }
  }
  body.erase("messages");
  body["prompt"] = prompt;
  for (auto key : {"temperature", "top_p", "max_tokens", "max_completion_tokens",
                   "frequency_penalty", "presence_penalty", "stop", "stream_options"})
    body.erase(key);
  if (body.contains("response_format") && body["response_format"].is_object() &&
      body["response_format"].value("type", "") == "text")
    body.erase("response_format");
  auto prepared = parseOpenAiGenerationRequest(std::move(body), opts);
  if (prepared.partial_images)
    throw OpenAiHttpError(400, "Use the Images API for partial images",
                          "invalid_request_error", "partial_images");
  if (!images.empty()) {
    auto base = std::move(images.front());
    images.erase(images.begin());
    for (auto &item : prepared.items) {
      item["image"] = base;
      if (!images.empty()) item["reference_images"] = images;
    }
  }
  return prepared;
}

struct OpenAiResult {
  std::string b64;
  int width, height;
};
using OpenAiProgress = std::function<void(int, int, const std::string &)>;
using OpenAiHandler = std::function<OpenAiResult(const nlohmann::json &,
                                                const OpenAiProgress &)>;

inline nlohmann::json openAiChatResponse(const std::string &id,
                                         const std::string &model,
                                         const nlohmann::json &choices,
                                         bool stream) {
  return {{"id", id}, {"model", model}, {"created", std::time(nullptr)},
          {"object", stream ? "chat.completion.chunk" : "chat.completion"},
          {"choices", choices}};
}

inline void writeOpenAiEvent(httplib::DataSink &sink, const std::string &data,
                             const std::string &type = "") {
  auto event = (type.empty() ? "" : "event: " + type + "\n") +
               "data: " + data + "\n\n";
  if (!sink.is_writable() || !sink.write(event.data(), event.size()))
    throw std::runtime_error("Client disconnected");
}

struct OpenAiJob {
  using Json = nlohmann::json;
  OpenAiPreparedRequest request;
  OpenAiHandler generate;
  std::shared_ptr<OpenAiImageStore> store;
  std::string model, origin, prefix;
  bool chat;

  Json run(httplib::DataSink *sink = nullptr) const {
    const auto id = chat ? "chatcmpl-" + openAiRandomId() : "";
    Json results = Json::array();
    OpenAiImageStore::Batch downloads;
    const std::string format = request.items.front().at("output_format");
    std::string size;
    for (size_t i = 0; i < request.items.size(); ++i) {
      const auto &item = request.items[i];
      int partial = 0;
      auto imageEvent = [&](const std::string &b64, bool final) {
        auto type = prefix + (final ? ".completed" : ".partial_image");
        Json event = {{"type", type}, {"b64_json", b64}, {"model", model},
                      {"created_at", std::time(nullptr)}, {"background", "opaque"},
                      {"output_format", format}, {"quality", "auto"},
                      {"size", final ? size : "auto"}, {"output_index", i}};
        if (final) {
          // Local inference has no billable OpenAI tokens.
          event["usage"] = {{"input_tokens", 0}, {"output_tokens", 0},
                            {"total_tokens", 0},
                            {"input_tokens_details", {{"text_tokens", 0},
                                                       {"image_tokens", 0}}}};
        } else {
          event["partial_image_index"] = partial++;
        }
        writeOpenAiEvent(*sink, event.dump(), type);
      };
      auto chatChunk = [&](const Json &delta, const Json &finish) {
        Json choice = {{"index", i}, {"delta", delta}, {"finish_reason", finish}};
        writeOpenAiEvent(*sink, openAiChatResponse(
            id, model, Json::array({choice}), true).dump());
      };
      if (sink && chat) chatChunk({{"role", "assistant"}, {"content", ""}}, nullptr);
      auto result = generate(item, [&](int, int, const std::string &preview) {
        if (!sink) return;
        if (!preview.empty() && partial < request.partial_images) {
          imageEvent(preview, false);
        } else {
          static constexpr char progress[] = ": progress\n\n";
          if (!sink->is_writable() || !sink->write(progress, sizeof(progress) - 1))
            throw std::runtime_error("Client disconnected");
        }
      });
      size = std::to_string(result.width) + "x" + std::to_string(result.height);
      if (chat || request.urls) {
        auto url = origin + downloads.add(base64_decode(result.b64), format);
        if (chat) {
          auto text = "![Generated image](" + url + ")";
          if (sink) {
            store->publish(std::move(downloads));
            downloads = {};
            chatChunk({{"content", text}}, nullptr);
            chatChunk(Json::object(), "stop");
          } else {
            results.push_back({{"index", i}, {"finish_reason", "stop"},
                               {"message", {{"role", "assistant"}, {"content", text}}}});
          }
        } else {
          results.push_back({{"url", url}});
        }
      } else if (sink) {
        imageEvent(result.b64, true);
      } else {
        results.push_back({{"b64_json", std::move(result.b64)}});
      }
    }
    if (sink) {
      writeOpenAiEvent(*sink, "[DONE]");
      return nullptr;
    }
    if (chat || request.urls) store->publish(std::move(downloads));
    if (chat) return openAiChatResponse(id, model, results, false);
    return {{"created", std::time(nullptr)}, {"model", model},
            {"output_format", format}, {"background", "opaque"},
            {"size", size}, {"data", std::move(results)}};
  }
};

inline void registerOpenAiRoutes(httplib::Server &server, OpenAiRouteOptions opts,
                                 OpenAiHandler generate) {
  if (opts.active_model.empty()) opts.active_model = "local-dream";
  auto store = std::make_shared<OpenAiImageStore>();
  server.Get(R"(/v1/images/files/[0-9a-f]{48})",
             [store](const httplib::Request &req, httplib::Response &res) {
    if (!store->get(req.path, res))
      setOpenAiError(res, 404, "Image expired or not found", "invalid_request_error");
  });
  auto handler = [opts, generate, store](const httplib::Request &req,
                                  httplib::Response &res) {
    try {
      requireOpenAiAuthorization(req, opts);
      // With no installed model the API is still discoverable, but aliases
      // must not advertise a model or dispatch to an empty callback.
      if (!generate) {
        if (req.method == "GET" && req.path == "/v1/models") {
          res.set_content(R"({"object":"list","data":[]})", "application/json");
          return;
        }
        if (req.method == "GET")
          throw OpenAiHttpError(404, "Model not found", "invalid_request_error", "model");
        throw OpenAiHttpError(503, "Install a local image model first", "server_error");
      }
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
      bool chat = req.path == "/v1/chat/completions";
      bool edit = req.path == "/v1/images/edits";
      OpenAiPreparedRequest prepared;
      if (edit) prepared = parseOpenAiEditRequest(req, opts);
      else if (chat) prepared = parseOpenAiChat(nlohmann::json::parse(req.body), opts);
      else prepared = parseOpenAiGenerationRequest(nlohmann::json::parse(req.body), opts);

      OpenAiJob job{std::move(prepared), generate, store, opts.active_model,
                    openAiOrigin(req), edit ? "image_edit" : "image_generation", chat};
      res.set_header("Cache-Control", "no-store");
      if (!job.request.stream) {
        res.set_content(job.run().dump(), "application/json");
        return;
      }
      res.set_header("X-Accel-Buffering", "no");
      res.set_chunked_content_provider("text/event-stream",
          [job = std::move(job)](size_t, httplib::DataSink &sink) {
        try {
          job.run(&sink);
        } catch (const std::exception &e) {
          if (!sink.is_writable()) return false;
          nlohmann::json error = {{"error", {{"message", e.what()},
                                              {"type", "server_error"}}}};
          auto data = "event: error\ndata: " +
              error.dump(-1, ' ', false, nlohmann::json::error_handler_t::replace) +
              "\n\n";
          if (!sink.write(data.data(), data.size())) return false;
        }
        sink.done();
        return true;
      });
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
  server.Post("/v1/chat/completions", handler);
}

#endif  // OPENAI_COMPAT_HPP
