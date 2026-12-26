package com.furay.app.ui.theme

import androidx.annotation.DrawableRes
import com.furay.app.R

enum class AppIcon(
    val id: String,
    val titleRes: Int,
    val aliasName: String,
    @DrawableRes val previewRes: Int
) {
    DARK("dark", R.string.theme_dark, "com.furay.app.MainActivityDefault", R.drawable.preview_icon_dark),
    PINK("pink", R.string.theme_cherry_blossom, "com.furay.app.MainActivityPink", R.drawable.preview_icon_pink),
    MINT("mint", R.string.theme_mint_fresh, "com.furay.app.MainActivityMint", R.drawable.preview_icon_mint),
    GOLD("gold", R.string.theme_gold, "com.furay.app.MainActivityGold", R.drawable.preview_icon_gold),
    PURPLE("purple", R.string.theme_neon_galaxy, "com.furay.app.MainActivityPurple", R.drawable.preview_icon_purple),
    NETFLIX("netflix", R.string.theme_netflix, "com.furay.app.MainActivityNetflix", R.drawable.preview_icon_netflix),
    SUMMER_SKY("summer_sky", R.string.theme_summer_sky, "com.furay.app.MainActivityUkraine", R.drawable.preview_icon_ukraine),
    PRIDE("pride", R.string.theme_pride, "com.furay.app.MainActivityPride", R.drawable.preview_icon_pride);

    companion object {
        fun fromId(id: String): AppIcon = entries.find { it.id == id } ?: DARK
    }
}
