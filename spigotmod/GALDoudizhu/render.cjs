const fs = require("fs"),
  { chromium } = require("playwright-core");
// Use the "svg cards/card fronts" directory from the pinned CC0 deck.
const { Resvg } = require("@resvg/resvg-js");
const path = require("node:path");
const fronts = process.argv[2];
if (!fronts) throw Error("Supply the card fronts directory (see README)");
const suits = ["spades", "hearts", "clubs", "diamonds"];
const ranks = "3 4 5 6 7 8 9 10 jack queen king ace 2".split(" ");
const providers = [];
const dir = "pack/assets/minecraft/";
fs.mkdirSync(dir + "textures/ddz", { recursive: true });
for (let i = 0; i < 54; i++) {
  const suit = suits[i % 4];
  const file =
    i < 52
      ? path.join(suit, ranks[i >> 2] + " of " + suit + ".svg")
      : path.join("jokers", (i === 52 ? "black" : "red") + " joker.svg");
  const svg = fs.readFileSync(path.join(fronts, file));
  // Vanilla font atlases use 256 px pages. Keep each complete face inside one page.
  const face = new Resvg(svg, {
    fitTo: { mode: "width", value: 180 },
  }).render();
  if (face.width !== 180 || face.height !== 252) throw Error(file);
  fs.writeFileSync(dir + "textures/ddz/c" + i + ".png", face.asPng());
  providers.push({
    type: "bitmap",
    file: "minecraft:ddz/c" + i + ".png",
    height: 24,
    ascent: 16,
    chars: [String.fromCharCode(0xe110 + i)],
  });
}
(async () => {
  const browser = await chromium.launch({ channel: "msedge" });
  try {
    const page = await browser.newPage({
      viewport: { width: 960, height: 640 },
    });
    await page.goto(
      require("url").pathToFileURL(process.cwd() + "/design.html").href,
    );
    await page.screenshot({ path: "preview.png" });
    const dir = "pack/assets/minecraft/";
    fs.mkdirSync(dir + "textures/ddz", { recursive: true });
    fs.mkdirSync(dir + "font", { recursive: true });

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

      providers.push({
        type: "bitmap",
        file: "minecraft:ddz/" + id + ".png",
        height: 16,
        ascent: 12,
        chars: [String.fromCharCode(0xe100 + Number(id.slice(1)))],
      });
    }
    for (let i = 0; i < 7; i++)
      providers.push({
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
