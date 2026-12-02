#!/usr/bin/env python3
"""Read original Minecraft PNGs; verify visible hunger fill without editing images."""
import json
from pathlib import Path
import struct
import zlib

FILL = (243, 182, 215)
EMPTY = (81, 70, 105)
FRAME = (23, 32, 60)
SCENARIOS = {
    "nearby-hunger-after-interactions", "hunger-half-cell-day-a", "hunger-seven-day-a",
    "hunger-full-day-a", "hunger-five-night-a", "hunger-five-night-b",
    "hunger-local-hidden-b", "hunger-visible-after-restore-b",
}


def require(value, message):
    if not value:
        raise ValueError(message)


def png_rows(path):
    data = path.read_bytes()
    require(data[:8] == b"\x89PNG\r\n\x1a\n", "PNG signature missing")
    offset, compressed, header = 8, bytearray(), None
    while offset < len(data):
        length = struct.unpack_from(">I", data, offset)[0]
        kind = data[offset + 4:offset + 8]
        body = data[offset + 8:offset + 8 + length]
        require(len(body) == length and offset + length + 12 <= len(data), "Truncated PNG chunk")
        crc = struct.unpack_from(">I", data, offset + 8 + length)[0]
        require(zlib.crc32(kind + body) & 0xffffffff == crc, "PNG chunk CRC mismatch")
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            compressed.extend(body)
        elif kind == b"IEND":
            break
        offset += length + 12
    require(header is not None, "PNG header missing")
    width, height, depth, color, compression, filtering, interlace = header
    require(0 < width <= 4096 and 0 < height <= 2160 and depth == 8 and color in (2, 6)
            and compression == filtering == interlace == 0, "Unsupported original PNG encoding")
    channels = 4 if color == 6 else 3
    stride = width * channels
    raw = zlib.decompress(compressed)
    require(len(raw) == (stride + 1) * height, "PNG decoded length mismatch")
    previous = bytearray(stride)
    rows = []
    for y in range(height):
        start = y * (stride + 1)
        mode = raw[start]
        row = bytearray(raw[start + 1:start + stride + 1])
        require(mode <= 4, "Unknown PNG filter")
        for x in range(stride):
            left = row[x - channels] if x >= channels else 0
            above = previous[x]
            corner = previous[x - channels] if x >= channels else 0
            if mode == 0:
                predictor = 0
            elif mode == 1:
                predictor = left
            elif mode == 2:
                predictor = above
            elif mode == 3:
                predictor = (left + above) // 2
            else:
                prediction = left + above - corner
                a, b, c = abs(prediction - left), abs(prediction - above), abs(prediction - corner)
                predictor = left if a <= b and a <= c else above if b <= c else corner
            row[x] = (row[x] + predictor) & 255
        rows.append(row)
        previous = row
    return width, height, channels, rows


def mean(colors):
    return [sum(color[index] for color in colors) / len(colors) for index in range(3)] if colors else None


def luminance(rgb):
    values = [value / 255 for value in rgb]
    values = [value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4 for value in values]
    return sum(value * weight for value, weight in zip(values, (0.2126, 0.7152, 0.0722)))


def inspect(path, expected):
    width, height, channels, rows = png_rows(path)
    samples = {"fill": [], "empty": [], "frame": []}
    points = []
    # The actual target is centered by the connected client's ordinary camera direction.
    # Exclude the hotbar/chat and right-side vanilla toasts; do not crop or rewrite the PNG.
    bounds = (width // 4, 0, width * 3 // 4, height * 7 // 20)
    for y in range(bounds[1], bounds[3]):
        row = rows[y]
        for x in range(bounds[0], bounds[2]):
            at = x * channels
            if channels == 4 and row[at + 3] < 240:
                continue
            rgb = tuple(row[at:at + 3])
            for name, target in (("fill", FILL), ("empty", EMPTY), ("frame", FRAME)):
                if max(abs(a - b) for a, b in zip(rgb, target)) <= 14:
                    samples[name].append(rgb)
                    if name in ("fill", "empty"):
                        points.append((x, y))
                    break
    counts = {name: len(values) for name, values in samples.items()}
    total = counts["fill"] + counts["empty"]
    expected_fraction = expected["value"] / expected["max"]
    result = {"analysis": "original-framebuffer-pixels", "region": list(bounds),
              "eligible_for_bar": expected["eligibleForBar"], "expected_value": expected["value"],
              "maximum": expected["max"], "pixel_counts": counts,
              "mean_fill_rgb": mean(samples["fill"]), "mean_empty_rgb": mean(samples["empty"])}
    if not expected["eligibleForBar"]:
        result["status"] = "passed" if total == 0 else "failed"
        result["assertion"] = "No hunger-cell pixels while locally hidden"
        return result
    measured = counts["fill"] / total if total else None
    background = mean(samples["empty"] or samples["frame"])
    bright = mean(samples["fill"])
    contrast = (luminance(bright) + 0.05) / (luminance(background) + 0.05) if bright and background else None
    error = abs(measured - expected_fraction) if measured is not None else None
    result.update(measured_fill_fraction=measured, expected_fill_fraction=expected_fraction,
                  fraction_error=error, contrast_ratio=contrast,
                  contrast_reference="empty cells" if samples["empty"] else "frame")
    if points:
        result["cell_pixel_bounds"] = [min(x for x, _ in points), min(y for _, y in points),
                                       max(x for x, _ in points) + 1, max(y for _, y in points) + 1]
    result["status"] = "passed" if (total >= 100 and counts["fill"] >= 10 and error <= 0.04
                                             and contrast is not None and contrast >= 4.5) else "failed"
    result["assertion"] = "Visible fill tracks server value within 4 percentage points and has at least 4.5:1 contrast"
    return result


def verify(evidence_root, scenarios, clients):
    results = []
    for scenario in scenarios:
        if scenario.get("scenario") not in SCENARIOS:
            continue
        ack = next(entry for entry in clients[scenario["client_role"]]["commands"]
                   if entry["id"] == scenario["command_id"])
        value = inspect(evidence_root / "screenshots/connected" / scenario["screenshot"], ack["facts"]["hunger"])
        value.update(scenario=scenario["scenario"], file="screenshots/connected/" + scenario["screenshot"],
                     client_role=scenario["client_role"], day_time=scenario["day_time"])
        results.append(value)
    passed = len(results) == len(SCENARIOS) and all(value["status"] == "passed" for value in results)
    record = {"status": "passed" if passed else "failed", "required_captures": len(SCENARIOS),
              "original_images_edited": False, "results": results}
    destination = evidence_root / "results/hunger-pixel-results.json"
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(record, indent=2) + "\n")
    return record
