# Bundled Profile Avatar & Background Sources

All built-in profile avatars in Quern are bundled offline as `256×256` lossy WebP drawables in `app/src/main/res/drawable-nodpi/av_<key>.webp` (66 files, 798.4 KB total). Nothing is downloaded at runtime unless the user explicitly enters a custom `https://` avatar or background image URL.

---

## 1. Quern Crystal Profile Avatar Set (66 avatars)
- **Owner**: Shadow Studio (original artwork created for Quern)
- **Format**: Centred square crop, Lanczos resize to `256×256`, lossy WebP (`quality=85`), full-bleed circular crop (`ContentScale.Crop`, decoded at displayed size).
- **Compatibility**: Reused keys (`cat`, `fox`, `bear`, `lion`, `unicorn`, `owl`, `penguin`, `dragon`, `koala`, `frog`, `dog`, `panda`, `elephant`, `cow`, `pig`, `wolf`, `robot`, `astronaut`, `elf`, `ghost`, `alien`, `vampire`, `detective`, `ninja`, `viking`, `artist`) switch existing profiles seamlessly; removed keys and older aliases are mapped in `LegacyAvatarKeyMap` inside `ProfileAvatars.kt`. The old aliases `panda`, `ninja` and `gamer` became real avatars in the 66-avatar set.

### Animals (22)
`panther`, `eagle`, `dragon`, `penguin`, `cat`, `fox`, `bear`, `pegasus`, `lion`, `unicorn`, `bunny`, `owl`, `eagle_blue`, `wolf`, `phoenix`, `koala`, `frog`, `dog`, `panda`, `elephant`, `cow`, `pig`

### Characters (19)
`king`, `ruby`, `robot`, `star`, `crystal_head`, `mask_aurora`, `mask_jade`, `lamassu`, `head_crimson`, `astronaut`, `mask_ruby`, `elf`, `wizard`, `ghost`, `alien`, `vampire`, `detective`, `ninja`, `viking`

### People (25)
`girl_lilac`, `woman_amethyst`, `boy_mint`, `elder`, `woman_rose`, `man_navy`, `family`, `woman_blue`, `chef`, `artist`, `woman_hijab`, `man_beard`, `girl_apricot`, `man_paprika`, `woman_afro`, `man_flaxen`, `woman_scarlet`, `teen_glasses`, `woman_orchid`, `baseball_cap`, `woman_peacock`, `gamer`, `woman_vanilla`, `punk`, `queen`

---

## 2. Quern Serif Monogram & Profile Backgrounds
- **Owner**: Shadow Studio / Quern
- **Usage**: Obsidian glass medallion serif Monogram renderer (12 curated glass tints) and built-in profile backgrounds.
