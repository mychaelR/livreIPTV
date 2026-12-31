package com.livreiptv.app.data.parser

import java.text.Normalizer
import java.util.Locale

/**
 * Normaliza nomes de grupos/categorias vindos das listas M3U:
 *  - Remove hierarquia: "Canal aberto > Globo" -> "Abertos"
 *  - Remove sufixos de qualidade: "Abertos HD" -> "Abertos", "Filmes 4K" -> "Filmes"
 *  - Unifica categorias equivalentes: "Canais | Abertos", "Canal Aberto", "TV Aberta" -> "Abertos"
 *  - Consolida grupos por marca em categorias amplas (ex.: "Globo SP"/"Globo RJ" -> "Abertos",
 *    "Telecine"/"HBO" -> "Filmes", "ESPN"/"SporTV" -> "Esportes", "Cartoon"/"Disney" -> "Infantil")
 *  - Mantem o nome original caso a limpeza deixe o texto vazio.
 */
object GroupNameFormatter {
    private val BRACKET_QUALITY_REGEX = Regex(
        """\s*[\[\(\{]\s*(?:fhd|full\s*hd|hd|sd|4k|uhd|1080p?|720p?|h\.?264|h\.?265|hevc)\s*[\]\)\}]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_QUALITY_REGEX = Regex(
        """(?:[\s\-|/]+)(?:fhd|full\s*hd|fhd|hd|sd|4k|uhd|1080p?|720p?|h\.?264|h\.?265|hevc)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_PREFIX_REGEX = Regex(
        """^(?:(?:canais?|lista|grade|pacote|servidor)\s*(?:[|/:.\-]\s*|\bde\s+|\bdo\s+|\bda\s+))+""",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val COMBINING_MARKS_REGEX = Regex("""\p{M}+""")

    private val CATEGORY_ALIASES: Map<String, String> = mapOf(
        "aberto" to "Abertos",
        "abertos" to "Abertos",
        "aberta" to "Abertos",
        "abertas" to "Abertos",
        "canal aberto" to "Abertos",
        "canais abertos" to "Abertos",
        "canais aberto" to "Abertos",
        "tv aberta" to "Abertos",
        "tv aberto" to "Abertos",
        "tv aberta hd" to "Abertos",
        "canais basicos" to "Básicos",
        "basico" to "Básicos",
        "basicos" to "Básicos",
        "fechado" to "Fechados",
        "fechados" to "Fechados",
        "fechada" to "Fechados",
        "fechadas" to "Fechados",
        "canal fechado" to "Fechados",
        "canais fechados" to "Fechados",
        "tv fechada" to "Fechados",
        "tv fechado" to "Fechados",
        "tv por assinatura" to "Fechados",
        "canais pagos" to "Fechados",
        "pago" to "Fechados",
        "pagos" to "Fechados",
        "paga" to "Fechados",
        "pagas" to "Fechados",
        "esporte" to "Esportes",
        "esportes" to "Esportes",
        "esportivo" to "Esportes",
        "esportivos" to "Esportes",
        "noticia" to "Notícias",
        "noticias" to "Notícias",
        "jornalismo" to "Notícias",
        "jornal" to "Notícias",
        "filme" to "Filmes",
        "filmes" to "Filmes",
        "movie" to "Filmes",
        "movies" to "Filmes",
        "cinema" to "Filmes",
        "cinemas" to "Filmes",
        "serie" to "Séries",
        "series" to "Séries",
        "seriado" to "Séries",
        "seriados" to "Séries",
        "infantil" to "Infantil",
        "infantis" to "Infantil",
        "kids" to "Infantil",
        "crianca" to "Infantil",
        "criancas" to "Infantil",
        "desenho" to "Infantil",
        "desenhos" to "Infantil",
        "animacao" to "Infantil",
        "animacoes" to "Infantil",
        "documentario" to "Documentários",
        "documentarios" to "Documentários",
        "docs" to "Documentários",
        "variedade" to "Variedades",
        "variedades" to "Variedades",
        "entretenimento" to "Variedades",
        "diversos" to "Variedades",
        "diversas" to "Variedades",
        "musica" to "Música",
        "musicas" to "Música",
        "music" to "Música",
        "religiao" to "Religiosos",
        "religioso" to "Religiosos",
        "religiosos" to "Religiosos",
        "gospel" to "Religiosos",
        "evangelico" to "Religiosos",
        "evangelicos" to "Religiosos",
        "adulto" to "Adultos",
        "adultos" to "Adultos",
        "xxx" to "Adultos",
        "teste" to "Testes",
        "testes" to "Testes",
        "test" to "Testes",
        "premium" to "Premium",
        "canais premium" to "Premium",
        "canal premium" to "Premium",
        "4k" to "4K",
        "uhd" to "4K",
        "24 horas" to "24 Horas",
        "24 hora" to "24 Horas",
        "24h" to "24 Horas",
        "24horas" to "24 Horas"
    )

    private val OPEN_TV_PREFIXES = listOf(
        "globo", "globoplay", "rede globo", "sbt", "record", "recordtv", "band", "rede band",
        "redetv", "rede tv", "cultura", "tv cultura", "gazeta", "tv gazeta",
        "tv brasil", "tv aparecida", "aparecida", "futura", "loading", "ideal",
        "tv camara", "tv senado", "tv justica", "canal do boi", "canal rural",
        "rpc", "eptv", "nsc", "rbs", "rede bahia", "verdes mares", "anhanguera",
        "tv liberal", "liberal", "tv tapajos", "tv amazonia", "tv tempo", "tv morena",
        "tv centro america", "tv mirante", "tv clube", "tv sucesso", "tv asa branca",
        "tv cabo branco", "tv paraiba", "tv integracao", "tv alterosa", "tv minas",
        "tv grande minas", "tv tribuna", "tv vitoria", "tv progresso", "tv vale"
    )
    private val MOVIE_PREFIXES = listOf(
        "telecine", "hbo", "megapix", "cinemax", "paramount", "universal",
        "studio universal", "warner", "amc", "space", "tnt", "star", "sony",
        "fox", "fx", "dvd", "cine"
    )
    private val SERIES_PREFIXES = listOf("axn", "tnt series", "sony series", "warnertv", "warner tv")
    private val SPORTS_PREFIXES = listOf(
        "espn", "sportv", "spor tv", "sporter", "fox sports", "premier", "combate",
        "band sports", "tnt sports", "dazn", "eurosport", "nba", "nfl", "ufc",
        "formula 1", "f1", "conmebol", "libertadores", "brasileirao"
    )
    private val KIDS_PREFIXES = listOf(
        "cartoon", "cartoonito", "disney", "nick", "nickelodeon", "gulli",
        "gloob", "boomerang", "baby tv", "riot", "pokemon", "discovery kids"
    )
    private val NEWS_PREFIXES = listOf(
        "cnn", "bloomberg", "euronews", "france 24", "dw", "jovem pan",
        "globo news", "record news", "band news", "globonews", "recordnews",
        "bandnews", "antena 3", "rfi", "al jazeera"
    )
    private val DOCS_PREFIXES = listOf(
        "discovery", "history", "nat geo", "national geographic", "animal planet",
        "investigate", "h2", "id", "travel", "food network", "tlc", "home garden"
    )

    fun leafName(rawGroup: String): String {
        val original = rawGroup.trim()
        if (original.isEmpty()) return rawGroup

        val hasHierarchy = original.indexOf('>') >= 0 ||
            original.indexOf('\u203A') >= 0 ||
            original.indexOf('\u00BB') >= 0 ||
            original.indexOf('\u2192') >= 0
        var cleaned = if (hasHierarchy) {
            original.split('>', '\u203A', '\u00BB', '\u2192')
                .lastOrNull { it.isNotBlank() }
                ?.trim()
                ?: original
        } else {
            original
        }

        var previous: String
        do {
            previous = cleaned
            cleaned = BRACKET_QUALITY_REGEX.replace(cleaned, " ")
            cleaned = TRAILING_QUALITY_REGEX.replace(cleaned, " ")
            cleaned = GENERIC_PREFIX_REGEX.replace(cleaned, "")
            cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
            cleaned = cleaned.trim('-', '|', '/', ':', ' ', '\u2022')
        } while (cleaned != previous)

        if (cleaned.isEmpty()) return original

        val key = normalizeKey(cleaned)
        if (key.isEmpty()) return original

        CATEGORY_ALIASES[key]?.let { return it }

        // Palavras-chave de gênero têm prioridade sobre marcas
        // (ex.: "Globo News" -> Notícias, "Discovery Kids" -> Infantil).
        keywordCategory(key)?.let { return it }
        brandCategory(key)?.let { return it }

        return displayName(key)
    }

    private fun normalizeKey(value: String): String {
        val noAccents = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS_REGEX, "")
            .lowercase(Locale.ROOT)
        return noAccents
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
            .replace(MULTI_SPACE_REGEX, " ")
    }

    private fun keywordCategory(key: String): String? {
        val tokens = key.split(' ')
        fun has(vararg words: String): Boolean = words.any { it in tokens }

        if (has("news", "noticia", "noticias", "jornal", "jornalismo")) return "Notícias"
        if (has("esporte", "esportes", "esportivo", "esportiva", "sport", "sports", "futebol")) return "Esportes"
        if (has("infantil", "infantis", "kids", "kid", "desenho", "desenhos", "crianca", "criancas", "animacao", "animacoes")) return "Infantil"
        if (has("documentario", "documentarios", "documentary", "docs")) return "Documentários"
        if (has("filme", "filmes", "movie", "movies", "cinema", "cinemas")) return "Filmes"
        if (has("serie", "series", "seriado", "seriados")) return "Séries"
        if (has("aberto", "abertos", "aberta", "abertas")) return "Abertos"
        if (has("fechado", "fechados", "fechada", "fechadas", "pago", "pagos", "paga", "pagas", "assinatura")) return "Fechados"
        if (has("musica", "musicas", "music")) return "Música"
        if (has("religioso", "religiosos", "gospel", "religiao", "evangelico", "evangelicos")) return "Religiosos"
        if (has("variedade", "variedades", "entretenimento", "diversos", "diversas")) return "Variedades"
        if (has("adulto", "adultos", "xxx", "adult")) return "Adultos"
        if (has("teste", "testes", "test")) return "Testes"
        if (key == "24 horas" || key == "24 hora" || key == "24h" || key == "24horas") return "24 Horas"
        return null
    }

    private fun brandCategory(key: String): String? {
        // Também testa sem prefixos genéricos como "TV", "Canal" e "Rede"
        // para reconhecer "TV Globo", "TV Record", "Canal HBO", etc.
        val candidates = buildList {
            add(key)
            for (prefix in listOf("tv ", "canal ", "canais ", "rede ")) {
                if (key.startsWith(prefix)) add(key.removePrefix(prefix).trim())
            }
        }

        fun matches(candidate: String, prefix: String): Boolean {
            if (candidate == prefix) return true
            if (!candidate.startsWith(prefix)) return false
            val next = candidate.getOrNull(prefix.length) ?: return true
            return !next.isLetterOrDigit()
        }

        fun startsWith(prefix: String): Boolean = candidates.any { matches(it, prefix) }

        // Notícias e esportes primeiro (evita "Band Sports" virar Abertos, etc.)
        NEWS_PREFIXES.firstOrNull(::startsWith)?.let { return "Notícias" }
        SPORTS_PREFIXES.firstOrNull(::startsWith)?.let { return "Esportes" }
        KIDS_PREFIXES.firstOrNull(::startsWith)?.let { return "Infantil" }
        DOCS_PREFIXES.firstOrNull(::startsWith)?.let { return "Documentários" }
        SERIES_PREFIXES.firstOrNull(::startsWith)?.let { return "Séries" }
        MOVIE_PREFIXES.firstOrNull(::startsWith)?.let { return "Filmes" }
        OPEN_TV_PREFIXES.firstOrNull(::startsWith)?.let { return "Abertos" }
        return null
    }

    private fun displayName(key: String): String {
        val smallWords = setOf("de", "da", "do", "das", "dos", "e", "em", "para", "por", "com", "a", "o")
        return key.split(' ').mapIndexed { index, token ->
            when {
                token.isEmpty() -> token
                index > 0 && token in smallWords -> token
                token.length <= 3 && token.all { it.isLetter() } -> token.uppercase(Locale.ROOT)
                else -> token.replaceFirstChar { it.uppercase(Locale.ROOT) }
            }
        }.joinToString(" ")
    }
}
