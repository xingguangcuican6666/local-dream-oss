"""Run with the official openai package and the compiled openai_server fixture."""
import base64
import json
import struct
import subprocess
import sys
import unittest
import zlib
from urllib.error import HTTPError
from urllib.request import urlopen

import openai


def png(alpha):
    def chunk(name, payload):
        return (struct.pack(">I", len(payload)) + name + payload
                + struct.pack(">I", zlib.crc32(name + payload)))

    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes([0, 10, 20, 30, alpha])))
            + chunk(b"IEND", b""))


def unpack(result):
    return [json.loads(base64.b64decode(entry.b64_json)) for entry in result.data]


class Routes(unittest.TestCase):
    @classmethod
    def client(cls, *args):
        proc = subprocess.Popen([fixture, *args], stdout=subprocess.PIPE, text=True)
        cls.addClassCleanup(proc.wait)
        cls.addClassCleanup(proc.terminate)
        port = int(proc.stdout.readline())
        proc.stdout.close()
        client = openai.OpenAI(api_key="secret", max_retries=0, timeout=5,
                               base_url=f"http://127.0.0.1:{port}/v1")
        cls.addClassCleanup(client.close)
        return client

    @classmethod
    def setUpClass(cls):
        cls.api = cls.client()

    def test_models(self):
        model, = self.api.models.list().data
        self.assertEqual(model.id, "test-model")
        self.assertEqual(self.api.models.retrieve(model.id).object, "model")
        with self.assertRaises(openai.AuthenticationError):
            self.api.with_options(api_key="wrong").models.list()
        with self.assertRaises(openai.NotFoundError):
            self.api.models.retrieve("other")

    def test_empty_catalog(self):
        empty = self.client("empty")
        self.assertEqual(empty.models.list().data, [])
        with self.assertRaises(openai.AuthenticationError):
            empty.with_options(api_key="wrong").models.list()
        with self.assertRaises(openai.NotFoundError):
            empty.models.retrieve("local-dream")
        with self.assertRaises(openai.APIStatusError) as error:
            empty.images.generate(model="local-dream", prompt="render")
        self.assertEqual(error.exception.status_code, 503)

    def test_generation(self):
        response = self.api.images.generate(
            model="gpt-image-1", prompt="月光", size="auto", n=2, quality="high",
            stream=False, background="auto", output_format="jpeg",
            output_compression=80, extra_body={"seed": 123})
        self.assertGreater(response.created, 0)
        a, b = unpack(response)
        self.assertEqual((a["seed"], b["seed"]), (123, 124))
        self.assertEqual(a["output_format"], "jpeg")
        self.assertEqual(a["output_compression"], 80)
        self.assertEqual(a["prompt"], "月光")

    def test_dit_defaults(self):
        item, = unpack(self.api.images.generate(prompt="test", size="auto"))
        self.assertEqual((item["steps"], item["cfg"], item["width"], item["height"]),
                         (8, 1, 896, 1152))
        item, = unpack(self.api.images.generate(prompt="test", size="512x512",
                                                extra_body={"steps": 12, "cfg": 2.5}))
        self.assertEqual((item["steps"], item["cfg"], item["width"], item["height"]),
                         (12, 2.5, 512, 512))

    def test_encoded_output(self):
        for fmt, magic in [("png", b"\x89PNG"), ("jpeg", b"\xff\xd8")]:
            result = self.api.images.generate(prompt="render", output_format=fmt)
            self.assertEqual(result.output_format, fmt)
            self.assertEqual(result.model, "test-model")
            self.assertTrue(base64.b64decode(result.data[0].b64_json).startswith(magic))

    def test_upload(self):
        item, = unpack(self.api.images.edit(prompt="edit", image=png(255),
                                            mask=png(0), size="512x512"))
        self.assertEqual(base64.b64decode(item["image"]), png(255))
        mask = base64.b64decode(item["mask"])
        self.assertEqual(zlib.decompress(mask[mask.index(b"IDAT")+4:])[-1], 255)
        self.assertEqual(item["width"], 512)

    def test_references(self):
        images = [png(255), png(128)]
        with self.assertRaises(openai.BadRequestError):
            self.api.images.edit(prompt="edit", image=images)
        client = self.client("references")
        item, = unpack(client.images.edit(prompt="edit", image=images))
        self.assertEqual(base64.b64decode(item["image"]), images[0])
        self.assertEqual(base64.b64decode(item["reference_images"][0]), images[1])

    def test_json_edit(self):
        url = "data:image/png;base64," + base64.b64encode(png(255)).decode()
        item, = unpack(self.api.images.edit(prompt="edit", images=[{"image_url": url}]))
        self.assertEqual(base64.b64decode(item["image"]), png(255))

    def test_stream(self):
        events = list(self.api.images.generate(prompt="render", stream=True, partial_images=2))
        self.assertEqual([e.type for e in events], [
            "image_generation.partial_image", "image_generation.partial_image",
            "image_generation.completed"])
        self.assertEqual([e.partial_image_index for e in events[:-1]], [0, 1])
        for e in events:
            self.assertTrue(base64.b64decode(e.b64_json).startswith(b"\x89PNG"))
        events = list(self.api.images.edit(prompt="render", image=png(255),
                                           stream=True, partial_images=1))
        self.assertEqual([e.type for e in events],
                         ["image_edit.partial_image", "image_edit.completed"])
        self.assertEqual(events[-1].size, "1x1")

    def test_stream_error(self):
        with self.assertRaises(openai.APIError):
            list(self.api.images.generate(prompt="fail", stream=True))

    def test_urls(self):
        result = self.api.images.generate(prompt="render", n=2, response_format="url",
                                          output_format="jpeg")
        a, b = result.data
        self.assertNotEqual(a.url, b.url)
        self.assertIsNone(a.b64_json)
        self.assertNotIn("secret", a.url)
        with urlopen(a.url, timeout=5) as image:
            self.assertEqual(image.headers.get_content_type(), "image/jpeg")
            self.assertTrue(image.read().startswith(b"\xff\xd8"))
        with self.assertRaises(HTTPError) as error:
            urlopen(a.url[:-48] + "0" * 48, timeout=5)
        error.exception.close()
        self.assertEqual(error.exception.code, 404)

    def test_download_eviction(self):
        first = self.api.images.edit(prompt="render", image=png(255),
                                     response_format="url").data[0].url
        for _ in range(7):
            latest = self.api.images.generate(prompt="render", n=10, response_format="url")
        with self.assertRaises(HTTPError) as error:
            urlopen(first, timeout=5)
        error.exception.close()
        self.assertEqual(error.exception.code, 404)
        with urlopen(latest.data[0].url, timeout=5) as image:
            self.assertTrue(image.read().startswith(b"\x89PNG"))

    def test_auth_and_validation(self):
        wrong = self.api.with_options(api_key="invalid")
        with self.assertRaises(openai.AuthenticationError):
            wrong.chat.completions.create(model="test-model", messages=[])
        with self.assertRaises(openai.AuthenticationError):
            wrong.images.generate(prompt="render", stream=True)
        with self.assertRaises(openai.BadRequestError):
            self.api.images.generate(prompt="render", stream=True, response_format="url")
        with self.assertRaises(openai.BadRequestError):
            self.api.chat.completions.create(model="test-model", messages=[])

    def test_chat(self):
        messages = [{"role": "user", "content": "render"}]
        result = self.api.chat.completions.create(model="test-model", messages=messages)
        choice = result.choices[0]
        self.assertEqual(choice.finish_reason, "stop")
        self.assertEqual(choice.message.role, "assistant")
        url = choice.message.content.split("](")[1][:-1]
        with urlopen(url, timeout=5) as image:
            self.assertTrue(image.read().startswith(b"\x89PNG"))
        chunks = list(self.api.chat.completions.create(
            model="test-model", messages=messages, stream=True))
        self.assertEqual(chunks[0].choices[0].delta.role, "assistant")
        self.assertIn("/v1/images/files/", chunks[1].choices[0].delta.content)
        self.assertEqual(chunks[-1].choices[0].finish_reason, "stop")
        self.assertEqual(len({chunk.id for chunk in chunks}), 1)

    def test_chat_image(self):
        url = "data:image/png;base64," + base64.b64encode(png(255)).decode()
        messages = [{"role": "user", "content": [
            {"type": "text", "text": "edit"},
            {"type": "image_url", "image_url": {"url": url}}]}]
        result = self.api.chat.completions.create(model="test-model", messages=messages)
        with urlopen(result.choices[0].message.content.split("](")[1][:-1], timeout=5) as image:
            item = json.load(image)
        self.assertEqual(base64.b64decode(item["image"]), png(255))

    def test_errors(self):
        for field, value in [("n", 11), ("n", 1.5), ("partial_images", 4),
                             ("response_format", "raw"), ("output_format", "webp")]:
            with self.subTest(field=field), self.assertRaises(openai.BadRequestError) as err:
                self.api.images.generate(prompt="test", extra_body={field: value})
            self.assertEqual(err.exception.param, field)


if __name__ == "__main__":
    fixture = sys.argv.pop(1)
    unittest.main()
