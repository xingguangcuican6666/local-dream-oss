<div align="center">

# Local Dream <img src="./assets/icon.png" width="32" alt="Local Dream">

**Android Stable Diffusion with Snapdragon NPU acceleration**  
_Also supports CPU/GPU inference_

<img src="./assets/demo1.jpg" alt="App Demo" width="800">

</div>

## About this Repo

This project is **now open sourced and completely free**. Hope you enjoy it!

If you like it, please consider [sponsor](#-support-this-project) this project.

> [!NOTE]
> Currently focused on SD1.5 and SDXL models. SD2.1 is no longer maintained due to poor quality and limited popularity.
>
> **NPU support:**
>
> - SD1.5 models are supported on Snapdragon NPUs with Hexagon V68 architecture or newer.
> - SDXL models are supported on Snapdragon 8 Gen 3 and newer devices.
>
> CPU/GPU inference supports SD1.5 and imported SDXL MNN packages. Large SDXL
> models require substantially more memory than SD1.5.
>
> You can join our [telegram group](https://t.me/local_dream) for discussion or help with testing.

## User Guide

For certain reasons, all guides and documentation have been moved to [Guide Site](https://ld-guide.chino.icu).

## OpenAI Images API

Start a model in Local Dream and enable the OpenAI-compatible API. The base URL
on the device is `http://127.0.0.1:8081/v1`. From another device, enable LAN
access and replace 127.0.0.1 with the phone's address. Use a trusted network.
The optional Bearer key protects model and inference requests. Download links carry their own access tokens. Restart the backend
after changing the key or the API switch.

```python
import base64
from pathlib import Path
from openai import OpenAI

# Replace "local" with the configured key if authentication is enabled.
client = OpenAI(base_url="http://127.0.0.1:8081/v1", api_key="local", timeout=600)
model = client.models.list().data[0].id
result = client.images.generate(model=model, prompt="A lighthouse at dusk", size="auto")
Path("lighthouse.png").write_bytes(base64.b64decode(result.data[0].b64_json))
with open("lighthouse.png", "rb") as image:
    edited = client.images.edit(model=model, image=image, prompt="Add moonlight")
Path("moonlight.png").write_bytes(base64.b64decode(edited.data[0].b64_json))
```

- `GET /v1/models` and `GET /v1/models/{id}` expose the running model.
  `local-dream`, `default` and common GPT Image and DALL·E names are aliases.
  They never switch models or send prompts to a cloud service.
- `POST /v1/images/generations` accepts JSON. Request 1–10 images with `n`.
  Use `size="auto"` for backend defaults. Fixed canvases use the requested
  aspect ratio when supported. Check the actual `size` in the response.
- `POST /v1/images/edits` requires img2img. Upload `image` or `image[]` and an
  optional mask, or send JSON with `images` containing `image_url` data URLs.
  Transparent mask pixels mark the area to change. Additional images require
  a model with reference editing support.
- Output is `data[].b64_json` with `output_format` set to `png` (default) or
  `jpeg`. JPEG supports `output_compression`. Quality, style and input fidelity
  presets are accepted as hints only. Use `extra_body` for local controls such
  as `steps`, `cfg`, `seed` and `negative_prompt`.
- For generation or editing, set `stream=True` and `partial_images=0..3`.
  SSE events use `image_generation` or `image_edit` with `.partial_image` and
  `.completed` suffixes. Only models with previews emit intermediate frames.
  Streamed images always use Base64. Local billable token counts are zero.
- For a non-streaming download, use `response_format="url"`. Anyone with
  the link can download the image without a key. Links use the device's
  local HTTP address and expire after 10 minutes, on backend restart, or
  earlier if the in-memory cache reaches 64 images or 64 MiB. Save images
  promptly. Reverse proxies may need to rewrite the returned address.
- `POST /v1/chat/completions` accepts the final user message as an image
  prompt. Include text and `image_url` parts with Base64 data URLs for edits.
  The assistant returns a Markdown image link, also with `stream=True`.
  This adapter has no language model, conversation memory or tool calling.
  It does not fetch external URLs or resolve cloud file IDs.

```python
for event in client.images.generate(model=model, prompt="A snowy forest",
                                    stream=True, partial_images=2):
    if event.type == "image_generation.completed":
        Path("forest.png").write_bytes(base64.b64decode(event.b64_json))

result = client.images.generate(model=model, prompt="A canyon", response_format="url")
print(result.data[0].url)

chat = client.chat.completions.create(
    model=model, messages=[{"role": "user", "content": "Draw a red fox"}]
)
print(chat.choices[0].message.content)
```

<details>
<summary>Run SDK integration tests on Linux</summary>

The fixture uses the production HTTP routes and image codecs with a test
callback in place of device inference. Install the Python `openai` package
(tested with 3.76.1) and initialize the cpp-httplib, json and stb submodules.

```bash
d=app/src/main/cpp
g++ -std=c++17 -pthread -I$d/src -I$d/3rdparty/{cpp-httplib,json/include,json/include/nlohmann,stb} tests/openai_server.cpp -o /tmp/local-dream-api
python tests/openai_sdk.py /tmp/local-dream-api -v
```

</details>

## Credits & Acknowledgments

Local Dream is built on top of many excellent open-source projects. Sincere thanks to all the authors and contributors whose work made this project possible.

### C++ Libraries

- **[Qualcomm QNN SDK](https://www.qualcomm.com/developer/software/qualcomm-ai-engine-direct-sdk)** - NPU model execution
- **[alibaba/MNN](https://github.com/alibaba/MNN/)** - CPU model execution
- **[happyyzy/stable-diffusion.cpp](https://github.com/happyyzy/stable-diffusion.cpp)** - Deep performance optimizations for on-device DiT inference
- **[xtensor-stack](https://github.com/xtensor-stack)** - Tensor operations & scheduling
- **[mlc-ai/tokenizers-cpp](https://github.com/mlc-ai/tokenizers-cpp)** - Text tokenization
- **[yhirose/cpp-httplib](https://github.com/yhirose/cpp-httplib)** - HTTP server
- **[nothings/stb](https://github.com/nothings/stb)** - Image processing
- **[facebook/zstd](https://github.com/facebook/zstd)** - Model compression
- **[nlohmann/json](https://github.com/nlohmann/json)** - JSON processing

### Android Libraries

- **[square/okhttp](https://github.com/square/okhttp)** - HTTP client
- **[coil-kt/coil](https://github.com/coil-kt/coil)** - Image loading & processing
- **[MoyuruAizawa/Cropify](https://github.com/MoyuruAizawa/Cropify)** - Image cropping
- **AOSP, Material Design, Jetpack Compose** - UI framework

### Models

- **[CompVis/stable-diffusion](https://github.com/CompVis/stable-diffusion)** and all other model creators
- **[xinntao/Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN)** - Image upscaling
- **[Kim2091/UltraSharpV2](https://huggingface.co/Kim2091/UltraSharpV2)** - Image upscaling
- **[bhky/opennsfw2](https://github.com/bhky/opennsfw2)** - NSFW content filtering

---

## 💖 Support This Project

If you find Local Dream useful, please consider supporting its development:

### What Your Support Helps With:

- **Additional Models** - More AI model integrations
- **New Features** - Enhanced functionality and capabilities
- **Bug Fixes** - Continuous improvement and maintenance

<a href="https://ko-fi.com/xororz">
    <img height="36" style="border:0px;height:36px;" src="https://storage.ko-fi.com/cdn/kofi2.png?v=3" border="0" alt="Buy Me a Coffee at ko-fi.com" />
</a>
<a href="https://afdian.com/a/xororz">
    <img height="36" style="border-radius:12px;height:36px;" src="https://pic1.afdiancdn.com/static/img/welcome/button-sponsorme.jpg" alt="在爱发电支持我" />
</a>

Your sponsorship helps maintain and improve Local Dream for everyone!
