const fs = require("fs"),
  { chromium } = require("playwright-core");
(async () => {
  const browser = await chromium.launch({ channel: "msedge" });
  try {
    const page = await browser.newPage({
      viewport: { width: 960, height: 560 },
    });
    await page.goto(
      require("url").pathToFileURL(process.cwd() + "/design.html").href,
    );
    await page.screenshot({ path: "preview.png" });
    const dir = "pack/assets/minecraft/";
    fs.mkdirSync(dir + "textures/ddz", { recursive: true });
    fs.mkdirSync(dir + "font", { recursive: true });
    const providers = [];
    for (const [id, data] of await page.evaluate(async () =>
      Promise.all(
        [...document.querySelectorAll("svg")].map(async (el) => {
          const im = new Image();
          im.src =
            "data:image/svg+xml;charset=utf-8," +
            encodeURIComponent(el.outerHTML);
          await im.decode();
          let canvas = document.createElement("canvas");
          canvas.width = im.width;
          canvas.height = im.height;
          canvas.getContext("2d").drawImage(im, 0, 0);
          return [el.id, canvas.toDataURL().split(",")[1]];
        }),
      ),
    )) {
      fs.writeFileSync(
        dir + "textures/ddz/" + id + ".png",
        Buffer.from(data, "base64"),
      );
      const button = id.startsWith("b");
      providers.push({
        type: "bitmap",
        file: "minecraft:ddz/" + id + ".png",
        height: button ? 16 : 15,
        ascent: 12,
        chars: [
          String.fromCharCode((button ? 0xe100 : 0xe110) + Number(id.slice(1))),
        ],
      });
    }
    for (let i = 0; i < 7; i++) providers.push({
      type: "bitmap",
      file: "minecraft:ddz/b" + i + ".png",
      height: 11,
      ascent: 9,
      chars: [String.fromCharCode(0xe150 + i)],
    });
    fs.writeFileSync(dir + "font/default.json", JSON.stringify({ providers }));
    fs.writeFileSync(
      "pack/pack.mcmeta",
      JSON.stringify({
        pack: {
          description: "GAL • 斗地主",
          pack_format: 3,
          supported_formats: [3, 255],
          min_format: 3,
          max_format: 255,
        },
      }),
    );
  } finally {
    await browser.close();
  }
})();
