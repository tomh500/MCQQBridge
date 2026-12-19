"""Render supplied Legacy OBJ inventory meshes using their pinned material maps."""
from io import BytesIO


def mesh(entry, checked):
    import numpy as np
    from PIL import Image

    textures = {key: np.asarray(Image.open(BytesIO(checked(value))).convert("RGBA"))
                for key, value in entry["textures"].items()}
    vertices, uv, triangles = [], [], []
    material = None
    for line in checked(entry["obj"]).decode("utf8").splitlines():
        tokens = line.split()
        if not tokens:
            continue
        tag, *args = tokens
        if tag == "v":
            vertices.append(list(map(float, args[:3])))
        elif tag == "vt":
            uv.append(list(map(float, args[:2])))
        elif tag == "usemtl":
            material = args[0]
        elif tag == "f":
            face = [(int(v) - 1, int(t) - 1) for v, t, *_ in (ref.split("/") for ref in args)]
            for i in range(1, len(face) - 1):
                triangles.append((material, (face[0], face[i], face[i + 1])))

    return textures, np.array(vertices), np.array(uv), triangles


def render(entry, checked):
    import numpy as np
    from PIL import Image

    textures, vertices, uv, triangles = mesh(entry, checked)
    # Orthographic camera. Project into a supersampled depth buffer.
    size = 256
    camera = np.array([0.52, 0.29, 1.])
    camera /= np.linalg.norm(camera)
    right = np.cross([0, 1, 0], camera)
    right /= np.linalg.norm(right)
    points = np.array(vertices) @ np.array([right, np.cross(right, camera), camera]).T
    points -= (points.max(0) + points.min(0)) / 2
    points *= size * .93 / np.ptp(points[:, :2], axis=0).max()
    points[:, :2] += size / 2
    uv = np.array(uv)
    depth = np.full((size, size), -np.inf)
    pixels = np.zeros((size, size, 4), dtype=np.uint8)
    for material, face in triangles:
        tex = textures[material]
        vi, ti = zip(*face)
        tri = points[list(vi)]
        a, b, c = tri
        normal = np.cross(b - a, c - a)
        det = normal[2]
        if abs(det) < 1e-8:
            continue
        x0, y0 = np.floor(tri[:, :2].min(0)).astype(int)
        x1, y1 = np.ceil(tri[:, :2].max(0)).astype(int)
        iy, ix = np.mgrid[y0:y1, x0:x1]
        x, y = ix + .5 - a[0], iy + .5 - a[1]
        u = (x * (c[1] - a[1]) - y * (c[0] - a[0])) / det
        v = (y * (b[0] - a[0]) - x * (b[1] - a[1])) / det
        z = (1-u-v)*a[2] + u*b[2] + v*c[2]
        hit = (u >= -1e-7) & (v >= -1e-7) & (u+v <= 1.0000001) & (z > depth[iy, ix])
        if not hit.any():
            continue
        coords = np.stack((1-u[hit]-v[hit], u[hit], v[hit]), axis=1) @ uv[list(ti)]
        h, w = tex.shape[:2]
        colors = tex[((1-coords[:, 1]) % 1 * h).astype(int) % h,
                     (coords[:, 0] % 1 * w).astype(int) % w]
        opaque = colors[:, 3] > 0
        ys, xs = iy[hit][opaque], ix[hit][opaque]
        depth[ys, xs] = z[hit][opaque]
        normal *= np.sign(det) / np.linalg.norm(normal)
        shade = .68 + .36 * max(0, normal @ [-.37, -.53, .76])
        colors[:, :3] = np.clip(colors[:, :3] * shade, 0, 255)
        pixels[ys, xs] = colors[opaque]
    if not pixels[:, :, 3].any():
        raise ValueError("Empty inventory mesh")
    output = BytesIO()
    Image.fromarray(pixels).resize((64, 64), Image.Resampling.LANCZOS).save(output, "PNG")
    return output.getvalue()


def block_mesh(entry, checked):
    """Sample the textured OBJ surface into a 16-cell grid and merge matching runs."""
    import numpy as np
    from PIL import Image

    textures, vertices, uv, triangles = mesh(entry, checked)
    vertices -= vertices.min(0)
    vertices *= 15.999 / vertices.max()
    vertices[:, [0, 2]] += (16 - vertices.max(0)[[0, 2]]) / 2
    cells = {}
    for material, face in triangles:
        vi, ti = zip(*face)
        points = vertices[list(vi)]
        steps = max(1, int(np.ceil(np.ptp(points, axis=0).max() * 3)))
        u, v = np.tril_indices(steps + 1)
        weights = np.stack((steps-u, u-v, v), axis=1) / steps
        coords = weights @ uv[list(ti)]
        tex = textures[material]
        h, w = tex.shape[:2]
        pixels = tex[((1-coords[:, 1]) * h).astype(int) % h, (coords[:, 0] * w).astype(int) % w]
        for point, color in zip((weights @ points).astype(int), pixels):
            if color[3]:
                cells[tuple(map(int, point))] = bytes(color)
    if not cells:
        raise ValueError("Empty block mesh")
    palette = {color: i for i, color in enumerate(sorted(set(cells.values())))}
    side = max(16, 1 << (((len(palette) - 1).bit_length() + 1) // 2))
    atlas = Image.new("RGBA", (side, side))
    elements = []
    for color, index in palette.items():
        atlas.putpixel((index % side, index // side), tuple(color))
    for start in sorted(cells):
        if start not in cells:
            continue
        color = cells.pop(start)
        end = [n+1 for n in start]
        while cells.get((end[0], start[1], start[2])) == color:
            del cells[end[0], start[1], start[2]]
            end[0] += 1
        index = palette[color]
        x, y = index % side, index // side
        region = [16*t/side for t in (x, y, x+1, y+1)]
        elements.append({"from": start, "to": end, "faces": {
            face: {"uv": region, "texture": "#surface"}
            for face in ("north", "south", "east", "west", "up", "down")}})
    out = BytesIO()
    atlas.save(out, "PNG")
    return elements, out.getvalue()
