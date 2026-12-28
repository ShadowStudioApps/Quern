# Bundled Profile Avatar & Background Sources

All built-in profile avatars in Quern are bundled offline as `256×256` lossy WebP drawables in `app/src/main/res/drawable-nodpi/av_<key>.webp` (84 files, 1255.0 KB total). Nothing is downloaded at runtime unless the user explicitly enters a custom `https://` avatar or background image URL.

---

## 1. Quern Crystal Profile Avatar Set (84 avatars)
- **Owner**: Shadow Studio (artwork supplied by the owner for Quern)
- **Format**: `256×256` lossy WebP, cropped inside the medallion rim, drawn full-bleed in a circle (`ContentScale.Crop`, decoded at displayed size).
- **Compatibility**: every key a released version could save is either still present or mapped in `LegacyAvatarKeyMap` (`ProfileAvatars.kt`), covered by `ProfileArtworkTest`.

### Animals (27)
`red_panda`, `arctic_fox`, `owl_mascot`, `penguin_chick`, `tabby_cat`, `panther`, `eagle`, `dragon`, `penguin`, `cat`, `fox`, `bear`, `pegasus`, `lion`, `unicorn`, `bunny`, `owl`, `eagle_blue`, `wolf`, `phoenix`, `koala`, `frog`, `dog`, `panda`, `elephant`, `cow`, `pig`

### Characters (20)
`gold_robot`, `green_alien`, `hooded_assassin`, `gold_king`, `red_diamond`, `blue_crystal_star`, `diamond_man`, `iridescent_mask`, `green_orc`, `blue_winged_assyrian`, `dark_red_robot`, `blue_astronaut`, `red_gem_ring`, `green_elf`, `blue_wizard`, `ghost`, `vampire`, `detective`, `viking`, `crowned_purple_royal`

### People (37)
`teal_bob_girl`, `silver_curls_boy`, `auburn_braid_woman`, `cyan_streak_boy`, `curly_varsity_boy`, `pink_buns_girl`, `silver_beard_man`, `black_hair_star_girl`, `ginger_boy`, `box_braids_woman`, `blue_hair_headphones_boy`, `blonde_ponytail_girl`, `bearded_man`, `curly_gold_headband_girl`, `side_part_boy`, `silver_bun_woman`, `mint_twintails_girl`, `blond_blazer_boy`, `teal_hijab_woman`, `blue_hijab_woman`, `crystal_family`, `blue_ponytail_woman`, `chef`, `artist_woman`, `gold_bearded_man`, `peach_longhair_woman`, `red_beard_man`, `bronze_afro_woman`, `gold_man`, `red_bob_woman`, `silver_glasses_boy`, `purple_curly_woman`, `worker_cap_man`, `teal_hair_woman`, `purple_headphones_boy`, `blonde_crystal_woman`, `flame_hair_man`

---

## 2. Quern Serif Monogram & Profile Backgrounds
- **Owner**: Shadow Studio / Quern
- **Usage**: Obsidian glass medallion serif Monogram renderer (12 curated glass tints).
- **Backgrounds**: sixteen bundled WebP wallpapers (six theme wallpapers `crystal_*` with `1280×720` and `720×1280` files, and ten painted scenes `vivid_*` with `1672×941` and `530×940` files), each as `bg_*.webp`.
