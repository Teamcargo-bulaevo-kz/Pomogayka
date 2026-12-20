# Промпты для генерации недостающих рисунков

Прикрепи как референс исходную картинку сидящего лисёнка, вставь **общую часть** и **одну позу**. Сгенерируй несколько вариантов и выбери самый похожий на оригинал, где лапы не слиплись.

## Общая часть
```
Use the attached image as the exact character reference: the same cute chibi red fox cub,
same art style (soft 3D-like digital painting, fluffy fur), same colors (orange fur,
cream chest and muzzle, dark brown "socks" on all four legs, dark ear tips, big brown eyes
with one round white highlight), same proportions (big head, small body, big fluffy tail).

Technical requirements:
- ONE character, full body, nothing cropped, centered, 1024x1024
- plain pure white background (#FFFFFF), no ground shadow, no props, no text, no frame
- soft light from the top-left, same as the reference
- neutral calm face: eyes open, mouth closed
- all four legs and the tail clearly visible and NOT overlapping each other or the body
  where possible (gaps between legs), sharp clean silhouette
```

## Ракурсы для разворота (поза одна и та же — стоит на 4 лапах)
Добавь к каждому: `Pose: standing calmly on all four legs, tail held slightly up behind.`

| Файл | Добавь |
|---|---|
| turn_000 | `Camera: front view, the fox faces the viewer.` |
| turn_045 | `Camera: three-quarter front view, the fox is turned 45 degrees to the RIGHT, both eyes visible, the right side of the body visible.` |
| turn_090 | `Camera: strict side view (profile), the fox faces RIGHT, only one eye visible.` |
| turn_135 | `Camera: three-quarter back view, the fox is turned away 135 degrees, facing right and away from the viewer, we see the back, the tail and the right cheek, eyes not visible.` |
| turn_180 | `Camera: back view, the fox faces away from the viewer, we see the back of the head, the backs of the ears, the back and the big tail in the center.` |

## Цикл шага (профиль, мордой вправо)
| Файл | Поза |
|---|---|
| walk_01_contact | `Pose: walking, strict side view facing RIGHT. Contact phase: front-left paw stretched forward touching the ground, back-right paw stretched back, the other two paws under the body.` |
| walk_02_down | `Pose: walking, strict side view facing RIGHT. Down phase: front-left paw on the ground under the shoulder carrying the weight, body slightly lower, back-right paw lifting.` |
| walk_03_pass | `Pose: walking, strict side view facing RIGHT. Passing phase: front-right paw lifted and bent, passing the front-left paw, back-left paw on the ground.` |
| walk_04_up | `Pose: walking, strict side view facing RIGHT. Up phase: pushing off with the back paws, body at its highest point, front-right paw reaching forward.` |

## Позы покоя
| Файл | Поза |
|---|---|
| lie_sphinx | `Pose: lying on the belly like a sphinx, front view facing the viewer, both front paws stretched forward and lying flat side by side, hind legs tucked, tail lying to the right side on the ground, head up.` |
| sit_tail_wrapped | `Pose: sitting exactly like the reference (front view), but the big fluffy tail is wrapped around the front paws from the right side, tail tip lying in front of the paws.` |
| stand_front | `Pose: standing on all four legs, front view facing the viewer, front paws apart, body slightly visible behind the head, tail raised behind and visible on the right side.` |

## Совет
Генераторы плохо держат персонажа между запросами. Начни с turn_090 (профиль): он открывает ходьбу. Удачную картинку прикладывай как второй референс к следующим запросам.
