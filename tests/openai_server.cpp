// Host-only transport fixture. Exercise production routes without Android or QNN.
#include <iostream>
#include "OpenAiCompat.hpp"

int main(int argc, char **) {
  httplib::Server server;
  registerOpenAiRoutes(server, {false, true, "secret", "test-model", argc > 1},
      [](const OpenAiPreparedRequest &request, httplib::Response &res) {
        std::vector<std::string> images;
        for (const auto &item : request.items) {
          if (item["prompt"] == "render") {
            GenerationResult pixel{{12, 34, 56}, 1, 1, 3, 0, 0};
            images.push_back(encodeResultImage(pixel, item.at("output_format"),
                                               item.value("output_compression", 95)));
          } else {
            images.push_back(base64_encode(item.dump()));
          }
        }
        auto response = buildOpenAiImagesResponse(
            images, "test-model", request.items.front().at("output_format"), 1, 1);
        res.set_content(response.dump(), "application/json");
      });
  int port = server.bind_to_any_port("127.0.0.1");
  if (port <= 0) return 1;
  std::cout << port << std::endl;
  return server.listen_after_bind() ? 0 : 1;
}
