# (261223-0853) Рэйко

- **Исправлено замедление плиток в нижней части `Hold and drag to customize`**: проверка `SoftKeyView` заменена на строгую проверку самой клавиши пробела (`id` содержит `space` или `contentDescription` = `space`/`пробел`). Плитки `Undo` / `Settings` / `Resize` / `Next language` больше не замедляются никогда.
