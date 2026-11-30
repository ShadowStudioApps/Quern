package com.quern.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import com.quern.app.domain.model.AppLanguage

data class QuernStrings(
    val navHome: String,
    val navSearch: String,
    val navLibrary: String,
    val navSettings: String,
    val continueWatching: String,
    val all: String,
    val movies: String,
    val series: String,
    val servers: String,
    val switchProfileSubtitle: String,
    val posterSizeLabel: String,
    val posterShapeLabel: String,
    val posterCornerLabel: String,
    val manageProfilesLabel: String,
    val addProfileLabel: String
)

val EnglishStrings = QuernStrings(
    navHome = "Home",
    navSearch = "Search",
    navLibrary = "Library",
    navSettings = "Settings",
    continueWatching = "Continue Watching",
    all = "All",
    movies = "Movies",
    series = "Series",
    servers = "Servers",
    switchProfileSubtitle = "Switch between family and user profiles.",
    posterSizeLabel = "Poster Card Size",
    posterShapeLabel = "Poster Shape & Aspect",
    posterCornerLabel = "Poster Corner Style",
    manageProfilesLabel = "Manage Profiles",
    addProfileLabel = "Add New Profile"
)

val ArabicStrings = QuernStrings(
    navHome = "الرئيسية",
    navSearch = "بحث",
    navLibrary = "المكتبة",
    navSettings = "الإعدادات",
    continueWatching = "متابعة المشاهدة",
    all = "الكل",
    movies = "أفلام",
    series = "مسلسلات",
    servers = "السيرفرات",
    switchProfileSubtitle = "التبديل بين ملفات العائلة والمستخدمين.",
    posterSizeLabel = "حجم البطاقة",
    posterShapeLabel = "شكل ونسبة الصورة",
    posterCornerLabel = "استدارة الحواف",
    manageProfilesLabel = "إدارة البروفايلات",
    addProfileLabel = "إنشاء بروفايل جديد"
)

private val FrenchStrings = EnglishStrings.copy(
    navHome = "Accueil", navSearch = "Recherche", navLibrary = "Bibliothèque", navSettings = "Paramètres",
    continueWatching = "Reprendre", all = "Tout", movies = "Films", series = "Séries", servers = "Serveurs"
)

private val SpanishStrings = EnglishStrings.copy(
    navHome = "Inicio", navSearch = "Buscar", navLibrary = "Biblioteca", navSettings = "Ajustes",
    continueWatching = "Seguir viendo", all = "Todo", movies = "Películas", series = "Series", servers = "Servidores"
)

private val GermanStrings = EnglishStrings.copy(
    navHome = "Start", navSearch = "Suche", navLibrary = "Mediathek", navSettings = "Einstellungen",
    continueWatching = "Weiterschauen", all = "Alle", movies = "Filme", series = "Serien", servers = "Server"
)

private val TurkishStrings = EnglishStrings.copy(
    navHome = "Ana Sayfa", navSearch = "Ara", navLibrary = "Kütüphane", navSettings = "Ayarlar",
    continueWatching = "İzlemeye Devam Et", all = "Tümü", movies = "Filmler", series = "Diziler", servers = "Sunucular"
)

private val RussianStrings = EnglishStrings.copy(
    navHome = "Главная", navSearch = "Поиск", navLibrary = "Библиотека", navSettings = "Настройки",
    continueWatching = "Продолжить", all = "Все", movies = "Фильмы", series = "Сериалы", servers = "Серверы"
)

private val PortugueseStrings = EnglishStrings.copy(
    navHome = "Início", navSearch = "Buscar", navLibrary = "Biblioteca", navSettings = "Configurações",
    continueWatching = "Continuar assistindo", all = "Tudo", movies = "Filmes", series = "Séries", servers = "Servidores"
)

fun stringsFor(language: AppLanguage): QuernStrings = when (language.resolveEffective()) {
    AppLanguage.ARABIC -> ArabicStrings
    AppLanguage.FRENCH -> FrenchStrings
    AppLanguage.SPANISH -> SpanishStrings
    AppLanguage.GERMAN -> GermanStrings
    AppLanguage.TURKISH -> TurkishStrings
    AppLanguage.RUSSIAN -> RussianStrings
    AppLanguage.PORTUGUESE -> PortugueseStrings
    else -> EnglishStrings
}

val LocalQuernStrings = staticCompositionLocalOf { EnglishStrings }
