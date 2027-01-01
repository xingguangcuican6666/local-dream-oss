// Host-only transport fixture. Exercise production routes without Android or QNN.
#include <iostream>
#include "OpenAiCompat.hpp"

int main(int argc, char **argv) {
  httplib::Server server;
  OpenAiRouteOptions opts{false, true, "secret", "test-model", argc > 1};
  opts.generation_defaults = {{"steps", 8}, {"cfg", 1.0}, {"width", 896}, {"height", 1152}};
  if (argc > 1 && std::string(argv[1]) == "empty") {
    registerOpenAiRoutes(server, opts, {});
  } else {
    registerOpenAiRoutes(server, opts,
      [](const nlohmann::json &item, const OpenAiProgress &progress) {
        if (item["prompt"] == "fail") throw std::runtime_error("fixture error");
        if (item["prompt"] != "render")
          return OpenAiResult{base64_encode(item.dump()), 1, 1};
        GenerationResult pixel{{12, 34, 56}, 1, 1, 3, 0, 0};
        auto encoded = encodeResultImage(pixel, item.at("output_format"),
                                         item.value("output_compression", 95));
        progress(0, 4, "");
        if (item.at("show_diffusion_process"))
          for (int i = 1; i <= 4; ++i) progress(i, 4, encoded);
        return OpenAiResult{encoded, 1, 1};
      });
  }
  int port = server.bind_to_any_port("127.0.0.1");
  if (port <= 0) return 1;
  std::cout << port << std::endl;
  return server.listen_after_bind() ? 0 : 1;
}
