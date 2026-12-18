from dataclasses import dataclass


@dataclass(frozen=True)
class Study:
    title: str
    duration_ms: int
    poses: tuple[int, ...]
    labels: tuple[str, ...]
    origin: tuple[int, int]
    camera: tuple[int, int, int, int, int]
    detail: tuple[int, int, int, int]

    def frames(self, variant):
        return self.poses if variant == "poses" else range(-1, self.poses[-1] + 1)


STUDIES = {
    "discard": Study("Ink Shear", 350, (-1, 4, 8, 12, 20),
                     ("Capture", "Lift", "Turn", "Shear", "Clear"),
                     (192, 166), (-80, -8, 208, 104, 6), (128, 84, 356, 174)),
    "lock": Study("Positive Lock", 210, (-1, 2, 4, 7, 12),
                  ("Armed", "Swing", "Seat", "Glide", "Locked"),
                  (328, 48), (-26, -26, 52, 52, 12), (297, 23, 359, 73)),
    "reaction": Study("Ceramic Reaction", 400, (-1, 2, 6, 11, 23),
                      ("Before", "Contact", "Crown", "Arc", "Rest"),
                      (168, 91), (-26, -16, 52, 32, 16), (134, 73, 202, 109)),
}

LEVELS = (1, 2, 6, 4, 11, 8, 13, 3, 5, 1, 2, 3, 9, 6, 11, 13, 7, 3, 2, 6, 3, 9, 4, 2, 1)


def pop(frame):
    return 1 + .18 * max(0, min(frame / 6.6, (16.8 - frame) / 10.2))
