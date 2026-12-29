"""Run with the official openai package and the compiled openai_server fixture."""
import base64
import json
import struct
import subprocess
import sys
import unittest
import zlib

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

    def test_errors(self):
        for field, value in [("n", 11), ("n", 1.5), ("stream", True),
                             ("response_format", "url"), ("output_format", "webp")]:
            with self.subTest(field=field), self.assertRaises(openai.BadRequestError) as err:
                self.api.images.generate(prompt="test", extra_body={field: value})
            self.assertEqual(err.exception.param, field)


if __name__ == "__main__":
    fixture = sys.argv.pop(1)
    unittest.main()
