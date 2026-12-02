"""Just enough NBT to read and change a Minecraft level.dat (gzip, big-endian), with the standard library only."""
import gzip
import struct

END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTE_ARRAY, STRING, LIST, COMPOUND, INT_ARRAY, LONG_ARRAY = range(13)


class Tag:
    """A value with its NBT type, so writing it back keeps the type it was read with."""

    def __init__(self, kind, value, elem=None):
        self.kind, self.value, self.elem = kind, value, elem

    def __repr__(self):
        return f"Tag({self.kind}, {self.value!r})"


def _read(buf, pos, kind):
    if kind == BYTE:
        return struct.unpack_from(">b", buf, pos)[0], pos + 1
    if kind == SHORT:
        return struct.unpack_from(">h", buf, pos)[0], pos + 2
    if kind == INT:
        return struct.unpack_from(">i", buf, pos)[0], pos + 4
    if kind == LONG:
        return struct.unpack_from(">q", buf, pos)[0], pos + 8
    if kind == FLOAT:
        return struct.unpack_from(">f", buf, pos)[0], pos + 4
    if kind == DOUBLE:
        return struct.unpack_from(">d", buf, pos)[0], pos + 8
    if kind == BYTE_ARRAY:
        (n,) = struct.unpack_from(">i", buf, pos)
        return bytes(buf[pos + 4:pos + 4 + n]), pos + 4 + n
    if kind == STRING:
        (n,) = struct.unpack_from(">H", buf, pos)
        return buf[pos + 2:pos + 2 + n].decode("utf-8", "surrogatepass"), pos + 2 + n
    if kind == LIST:
        elem, n = struct.unpack_from(">bi", buf, pos)
        pos += 5
        items = []
        for _ in range(max(0, n)):
            v, pos = _read(buf, pos, elem)
            items.append(Tag(elem, v) if elem != COMPOUND else Tag(COMPOUND, v))
        return (elem, items), pos
    if kind == COMPOUND:
        out = {}
        while True:
            t = buf[pos]
            pos += 1
            if t == END:
                return out, pos
            name, pos = _read(buf, pos, STRING)
            v, pos = _read(buf, pos, t)
            out[name] = Tag(t, v)
    if kind == INT_ARRAY:
        (n,) = struct.unpack_from(">i", buf, pos)
        return list(struct.unpack_from(f">{n}i", buf, pos + 4)), pos + 4 + 4 * n
    if kind == LONG_ARRAY:
        (n,) = struct.unpack_from(">i", buf, pos)
        return list(struct.unpack_from(f">{n}q", buf, pos + 4)), pos + 4 + 8 * n
    raise ValueError(f"unknown NBT tag {kind}")


def _write(out, kind, value):
    if kind == BYTE:
        out += struct.pack(">b", value)
    elif kind == SHORT:
        out += struct.pack(">h", value)
    elif kind == INT:
        out += struct.pack(">i", value)
    elif kind == LONG:
        out += struct.pack(">q", value)
    elif kind == FLOAT:
        out += struct.pack(">f", value)
    elif kind == DOUBLE:
        out += struct.pack(">d", value)
    elif kind == BYTE_ARRAY:
        out += struct.pack(">i", len(value)) + value
    elif kind == STRING:
        b = value.encode("utf-8", "surrogatepass")
        out += struct.pack(">H", len(b)) + b
    elif kind == LIST:
        elem, items = value
        out += struct.pack(">bi", elem if items else (elem or END), len(items))
        for it in items:
            _write(out, elem, it.value)
    elif kind == COMPOUND:
        for name, tag in value.items():
            out += struct.pack(">b", tag.kind)
            _write(out, STRING, name)
            _write(out, tag.kind, tag.value)
        out += b"\x00"
    elif kind == INT_ARRAY:
        out += struct.pack(f">i{len(value)}i", len(value), *value)
    elif kind == LONG_ARRAY:
        out += struct.pack(f">i{len(value)}q", len(value), *value)
    else:
        raise ValueError(f"unknown NBT tag {kind}")


def load(path):
    """The root compound of a gzipped NBT file, and the root's name."""
    with gzip.open(path, "rb") as f:
        buf = f.read()
    if buf[0] != COMPOUND:
        raise ValueError("not an NBT compound")
    name, pos = _read(buf, 1, STRING)
    root, _ = _read(buf, pos, COMPOUND)
    return root, name


def save(path, root, name=""):
    out = bytearray(b"\x0a")
    _write(out, STRING, name)
    _write(out, COMPOUND, root)
    with gzip.open(path, "wb") as f:
        f.write(bytes(out))
