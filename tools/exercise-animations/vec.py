"""Small vector helpers on numpy arrays. Axes of the scene: x = the person's right, y = forward, z = up."""
import math

import numpy as np

X, Y, Z = np.eye(3)


def V(*a):
    return np.array(a if len(a) > 1 else a[0], dtype=float)


def norm(v):
    v = np.asarray(v, float)
    n = np.linalg.norm(v)
    return v / n if n > 1e-9 else v


def rx(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def ry(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def rz(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def about(axis, d):
    """Rotation by d degrees about an axis."""
    a = norm(axis)
    r = math.radians(d)
    k = np.array([[0, -a[2], a[1]], [a[2], 0, -a[0]], [-a[1], a[0], 0]])
    return np.eye(3) + math.sin(r) * k + (1 - math.cos(r)) * (k @ k)


def swing(a, b):
    """The smallest rotation that takes direction a to direction b."""
    a, b = norm(a), norm(b)
    ax = np.cross(a, b)
    if np.linalg.norm(ax) < 1e-9:
        return np.eye(3) if a @ b > 0 else about(np.cross(a, X if abs(a[0]) < 0.9 else Y), 180)
    return about(ax, math.degrees(math.acos(max(-1.0, min(1.0, float(a @ b))))))


def perp(v, axis):
    """The part of v at right angles to axis, normalised."""
    axis = norm(axis)
    return norm(np.asarray(v, float) - axis * float(np.dot(v, axis)))


def frame(z=None, y=None, x=None):
    """A right-handed frame (columns x, y, z) from two directions; the first of z, y, x that is given stays exact."""
    if z is not None and y is not None:
        z = norm(z); y = perp(y, z); return np.column_stack([np.cross(y, z), y, z])
    if z is not None:
        z = norm(z); x = perp(x, z); return np.column_stack([x, np.cross(z, x), z])
    y = norm(y); x = perp(x, y); return np.column_stack([x, y, np.cross(x, y)])


def lerp(a, b, u):
    return np.asarray(a, float) * (1 - u) + np.asarray(b, float) * u if not np.isscalar(a) else a * (1 - u) + b * u


def sstep(x, a, b):
    t = np.clip((np.asarray(x, float) - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def mir(v):
    """Mirrors a vector to the person's other side."""
    return np.array([-v[0], v[1], v[2]], float)


def pol(deg, r=1.0, x=0.0):
    """A vector in the side plane: 0 = straight down, 90 = forward, 180 = up."""
    a = math.radians(deg)
    return np.array([x, r * math.sin(a), -r * math.cos(a)])
