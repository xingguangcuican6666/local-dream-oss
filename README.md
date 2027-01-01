<div align="center">

<img src="./assets/icon.png" width="96" alt="Local Dream OSS">

# Local Dream OSS

A chat-based image studio for Android. Generate and edit images on your device or connect to an OpenAI-compatible image API.

[Download APKs](https://github.com/xingguangcuican6666/local-dream-oss/releases) · [Builds](https://github.com/xingguangcuican6666/local-dream-oss/actions) · [Report an issue](https://github.com/xingguangcuican6666/local-dream-oss/issues)

</div>

## Install

Choose **one** signed APK from the same release. Both variants target arm64 Android devices.

| Variant | APK | What it includes |
| --- | --- | --- |
| Basic | `LocalDream_armv8a_<version>.apk` | Standard image studio |
| Filter | `LocalDream_armv8a_<version>_with_filter.apk` | The same studio with NSFW result filtering |

For a test build, open the Android Build run for your branch or pull request and download the individual artifact for your variant.

## Create and edit images

1. **Choose a model.** Select an installed model or add an API profile with a base URL, model ID and key if required. Save multiple profiles to switch providers. When you select an external provider, it receives your prompt and any reference image.
2. **Send a prompt.** Use **+** to attach a reference image and the sliders to adjust generation settings. Results appear in the conversation.
3. **Refine the result.** Send a follow-up such as “Keep the composition and change the light to sunset.” The previous result becomes the reference image automatically. Remove the reference to start from text alone.
4. **Revisit an idea.** Tap a sent prompt to select text. Long-press a message to copy it, reuse its settings or start a branch. Long-press a conversation in the sidebar to rename or delete it.

Open **Gallery** to search images by prompt as you type. Open a result, choose **Edit**, then send a prompt to start a new conversation with that image.

## Local model support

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

## Publishing releases

Push to `dev` or `main` after updating `versionName` or `versionCode` in `app/build.gradle.kts`, or run **Release** manually in GitHub Actions. The workflow creates a draft tagged `v<versionName>-<versionCode>`, runs Android Build and publishes after both signed APKs upload successfully. A failed build leaves the draft available for a retry on the same commit. Existing published versions are skipped.

Signing uses the repository secrets `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`.

## Serve the OpenAI Images API from your phone

With the OpenAI-compatible API enabled, opening Local Dream OSS in local mode starts
the server at `http://127.0.0.1:8081/v1`. It serves the selected local model or
the first compatible installed model. The first image generation or edit request loads
the model. Checking `/health` or listing models keeps the weights unloaded.
If no model is available, `GET /v1/models` returns an empty list and generation
returns HTTP 503. Download or import a local model in the app to get started.

For access from another device, set a Bearer key, enable LAN access on a trusted
network and replace 127.0.0.1 with the phone's address. Download links carry
their own access tokens. Changes to the API switch and key apply automatically.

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

## Licensing

- **Local Dream OSS changes.** Original additions and modifications by the Local Dream OSS maintainers are licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE-PolyForm-Noncommercial-1.0.0.txt) (`PolyForm-Noncommercial-1.0.0`). These include the chat-based image studio, gallery search, external model profiles and the cloud icon.
- **Upstream work.** Material from [xororz/local-dream](https://github.com/xororz/local-dream) remains under [CC BY-NC 4.0](LICENSE). In files containing both upstream material and our changes, PolyForm applies only to our original contributions.
- **Third-party material.** Libraries, models and other third-party assets retain their respective licenses.

When redistributing the combined project, include both license texts and preserve applicable attribution, modification and third-party notices.

## Credits & Acknowledgments

Local Dream OSS is based on [Local Dream](https://github.com/xororz/local-dream). Thank you to **xororz** and the upstream contributors for building the original Android app and its on-device image generation engine.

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
