package com.quern.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import com.quern.app.domain.model.AppLanguage

data class QuernStrings(
    val navHome: String,
    val navDiscover: String,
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
    navDiscover = "Discover",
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
    navDiscover = "اكتشف",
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

private val FrenchStrings = QuernStrings(
    navHome = "Accueil",
    navDiscover = "Découvrir",
    navSearch = "Recherche",
    navLibrary = "Bibliothèque",
    navSettings = "Paramètres",
    continueWatching = "Reprendre",
    all = "Tout",
    movies = "Films",
    series = "Séries",
    servers = "Serveurs",
    switchProfileSubtitle = "Basculer entre les profils de la famille.",
    posterSizeLabel = "Taille des affiches",
    posterShapeLabel = "Format des affiches",
    posterCornerLabel = "Coins des affiches",
    manageProfilesLabel = "Gérer les profils",
    addProfileLabel = "Nouveau profil"
)

private val SpanishStrings = QuernStrings(
    navHome = "Inicio",
    navDiscover = "Explorar",
    navSearch = "Buscar",
    navLibrary = "Biblioteca",
    navSettings = "Ajustes",
    continueWatching = "Seguir viendo",
    all = "Todo",
    movies = "Películas",
    series = "Series",
    servers = "Servidores",
    switchProfileSubtitle = "Cambia entre perfiles familiares y de usuario.",
    posterSizeLabel = "Tamaño de póster",
    posterShapeLabel = "Formato del póster",
    posterCornerLabel = "Esquinas del póster",
    manageProfilesLabel = "Gestionar perfiles",
    addProfileLabel = "Añadir perfil"
)

private val GermanStrings = QuernStrings(
    navHome = "Start",
    navDiscover = "Entdecken",
    navSearch = "Suche",
    navLibrary = "Mediathek",
    navSettings = "Einstellungen",
    continueWatching = "Weiterschauen",
    all = "Alle",
    movies = "Filme",
    series = "Serien",
    servers = "Server",
    switchProfileSubtitle = "Zwischen Familien- und Nutzerprofilen wechseln.",
    posterSizeLabel = "Postergröße",
    posterShapeLabel = "Posterformat",
    posterCornerLabel = "Posterecken",
    manageProfilesLabel = "Profile verwalten",
    addProfileLabel = "Neues Profil"
)

private val TurkishStrings = QuernStrings(
    navHome = "Ana Sayfa",
    navDiscover = "Keşfet",
    navSearch = "Ara",
    navLibrary = "Kütüphane",
    navSettings = "Ayarlar",
    continueWatching = "İzlemeye Devam Et",
    all = "Tümü",
    movies = "Filmler",
    series = "Diziler",
    servers = "Sunucular",
    switchProfileSubtitle = "Aile ve kullanıcı profilleri arasında geçiş yapın.",
    posterSizeLabel = "Afiş Boyutu",
    posterShapeLabel = "Afiş Şekli ve Oranı",
    posterCornerLabel = "Afiş Köşe Stili",
    manageProfilesLabel = "Profilleri Yönet",
    addProfileLabel = "Yeni Profil Ekle"
)

private val RussianStrings = QuernStrings(
    navHome = "Главная",
    navDiscover = "Обзор",
    navSearch = "Поиск",
    navLibrary = "Библиотека",
    navSettings = "Настройки",
    continueWatching = "Продолжить",
    all = "Все",
    movies = "Фильмы",
    series = "Сериалы",
    servers = "Серверы",
    switchProfileSubtitle = "Переключение между семейными и личными профилями.",
    posterSizeLabel = "Размер постеров",
    posterShapeLabel = "Формат постеров",
    posterCornerLabel = "Углы постеров",
    manageProfilesLabel = "Профили",
    addProfileLabel = "Новый профиль"
)

private val PortugueseStrings = QuernStrings(
    navHome = "Início",
    navDiscover = "Explorar",
    navSearch = "Buscar",
    navLibrary = "Biblioteca",
    navSettings = "Configurações",
    continueWatching = "Continuar assistindo",
    all = "Tudo",
    movies = "Filmes",
    series = "Séries",
    servers = "Servidores",
    switchProfileSubtitle = "Alterne entre perfis da família e de usuários.",
    posterSizeLabel = "Tamanho dos pôsteres",
    posterShapeLabel = "Formato dos pôsteres",
    posterCornerLabel = "Cantos dos pôsteres",
    manageProfilesLabel = "Gerenciar perfis",
    addProfileLabel = "Adicionar perfil"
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
