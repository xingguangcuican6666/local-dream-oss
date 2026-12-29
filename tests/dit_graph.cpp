// Build Qwen 2.1 and Z-Image graphs without weight data. Exercise the segment
// planner used before HTP sampling, using the host ggml allocator for sizing.
#include "model/diffusion/qwen_image_2_1.hpp"
#include "model/diffusion/z_image.hpp"
#include "ggml-cpu.h"
#include <cstdio>

// Generate weight metadata for matrix projections only. Norms and biases
// remain full precision. No model downloads or tensor data are needed.
template <typename Model>
auto initWeights(Model &model, ggml_context *ctx, ggml_type type) {
  std::map<std::string, ggml_tensor *> params;
  model.init(ctx);
  model.get_param_tensors(params);
  String2TensorStorage storage;
  for (auto &[name, tensor] : params)
    if (tensor->ne[1] > 1) storage[name].type = type;
  model.init(ctx, storage);
  model.get_param_tensors(params);
  std::unordered_set<const ggml_tensor *> weights;
  for (auto &[name, tensor] : params) weights.insert(tensor);
  return weights;
}

bool checkSegments(const sd::ggml_graph_cut::Plan &plan, ggml_cgraph *graph,
                   ggml_type expected) {
  size_t maximum = 0, matrices = 0;
  std::unordered_set<ggml_tensor *> seen;
  for (const auto &segment : plan.segments) {
    size_t bytes = segment.compute_buffer_size;
    for (auto *tensor : sd::ggml_graph_cut::param_tensors(graph, segment)) {
      if (!seen.insert(tensor).second) {
        fprintf(stderr, "Repeated weight %s in %s\n", tensor->name, segment.group_name.c_str());
        return false;
      }
      if (tensor->type == expected) ++matrices;
      bytes += ggml_nbytes(tensor);
    }
    maximum = std::max(maximum, bytes);
  }
  printf("Peak segment weights + host scratch: %zu MiB\n", maximum >> 20);
  return matrices > 0 && maximum < (2774ull << 20);
}

int checkQwen() {
  auto backend = ggml_backend_cpu_init();
  auto ctx = ggml_init({128u << 20, nullptr, true});
  Qwen::QwenImage21Config config;
  Qwen::QwenImage21Model model(config);
  auto weights = initWeights(model, ctx, GGML_TYPE_F8_E4M3);
  GGMLRunnerContext runner;
  runner.ggml_ctx = ctx;
  runner.backend = backend;
  runner.flash_attn_enabled = true;
  auto layout = Qwen::QwenImage21Layout::build(16, {}, {{32, 32}});
  auto graph = ggml_new_graph_custom(ctx, 32768, false);
  ggml_set_name(ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 1), "ggml_runner_build_in_tensor:one");
  auto out = model.forward(
      &runner, ggml_new_tensor_4d(ctx, GGML_TYPE_F32, 32, 32, 64, 1),
      ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 1),
      ggml_new_tensor_3d(ctx, GGML_TYPE_F32, config.context_dim, 16, 1), {},
      ggml_new_tensor_4d(ctx, GGML_TYPE_F32, 2, 2, config.head_dim / 2, layout.positions.size()),
      ggml_new_tensor_1d(ctx, GGML_TYPE_I32, layout.positions.size()), layout,
      {ggml_new_tensor_2d(ctx, GGML_TYPE_F32, 16, 16), nullptr});
  ggml_build_forward_expand(graph, out);
  auto plan = sd::ggml_graph_cut::build_plan(backend, graph, weights, "qwen_image_2_1");
  printf("layers=%d segments=%zu valid=%d\n", static_cast<int>(config.num_layers), plan.segments.size(), plan.valid);
  if (!plan.valid || !plan.has_cuts || plan.segments.size() != config.num_layers + 2u) return 1;
  if (!checkSegments(plan, graph, GGML_TYPE_F8_E4M3)) return 1;
  for (int i = 0; i < config.num_layers; ++i)
    if (plan.segments[i + 1].group_name != "qwen_image_2_1.transformer_blocks." + std::to_string(i))
      return 1;
  ggml_free(ctx);
  ggml_backend_free(backend);
  return 0;
}

int checkZImage() {
  auto backend = ggml_backend_cpu_init();
  auto ctx = ggml_init({128u << 20, nullptr, true});
  ZImage::ZImageConfig config;
  ZImage::ZImageModel model(config);
  auto weights = initWeights(model, ctx, GGML_TYPE_Q4_0);
  GGMLRunnerContext runner;
  runner.ggml_ctx = ctx;
  runner.backend = backend;
  runner.flash_attn_enabled = true;
  auto graph = ggml_new_graph_custom(ctx, 32768, false);
  ggml_set_name(ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 1), "ggml_runner_build_in_tensor:one");
  auto out = model.forward(
      &runner, ggml_new_tensor_4d(ctx, GGML_TYPE_F32, 128, 128, 16, 1),
      ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 1),
      ggml_new_tensor_3d(ctx, GGML_TYPE_F32, config.cap_feat_dim, 241, 1),
      ggml_new_tensor_4d(ctx, GGML_TYPE_F32, 2, 2, config.head_dim / 2, 4096 + 256));
  ggml_build_forward_expand(graph, out);
  auto plan = sd::ggml_graph_cut::build_plan(backend, graph, weights, "z_image");
  printf("layers=%d segments=%zu valid=%d\n", static_cast<int>(config.num_layers), plan.segments.size(), plan.valid);
  if (!plan.valid || !plan.has_cuts || !checkSegments(plan, graph, GGML_TYPE_Q4_0))
    return 1;
  ggml_free(ctx);
  ggml_backend_free(backend);
  return 0;
}

int main() { return checkQwen() || checkZImage(); }
