package ir.tino.assistant.system

object Transliteration {

    private val finglishToPersian: Map<String, String> = mapOf(
        "mohammad" to "محمد",
        "muhammad" to "محمد",
        "mohamad" to "محمد",
        "mohsen" to "محسن",
        "mohsin" to "محسن",
        "hossein" to "حسین",
        "hussein" to "حسین",
        "hosein" to "حسین",
        "hoseyn" to "حسین",
        "reza" to "رضا",
        "riza" to "رضا",
        "ali" to "علی",
        "aly" to "علی",
        "zahra" to "زهرا",
        "zahraa" to "زهرا",
        "fatemeh" to "فاطمه",
        "fatima" to "فاطمه",
        "fatemeh" to "فاطمه",
        "amir" to "امیر",
        "hossein" to "حسین",
        "karimi" to "کریمی",
        "ahmadi" to "احمدی",
        "rezaei" to "رضایی",
        "rezai" to "رضایی",
        "rezayi" to "رضایی",
        "mohammadi" to "محمدی",
        "mohamadi" to "محمدی",
        "zahra" to "زهرا",
        "zahraa" to "زهرا",
        "sara" to "سارا",
        "sarah" to "سارا",
        "fatemeh" to "فاطمه",
        "fatima" to "فاطمه",
        "maryam" to "مریم",
        "mariam" to "مریم",
        "zainab" to "زینب",
        "zeynab" to "زینب",
        "zeyneb" to "زینب",
        "zahra" to "زهرا",
        "zahraa" to "زهرا",
        "narges" to "نرگس",
        "narges" to "نرگس",
        "mohammadreza" to "محمدرضا",
        "amirhossein" to "امیرحسین",
        "amirhossein" to "امیرحسین",
        "gholam" to "غلام",
        "qolam" to "غلام",
        "ghasem" to "قاسم",
        "qasem" to "قاسم",
        "kazem" to "کاظم",
        "kazim" to "کاظم",
        "jafar" to "جعفر",
        "jaafar" to "جعفر",
        "hassan" to "حسن",
        "hasan" to "حسن",
        "hassan" to "حسن",
        "hoseyn" to "حسین",
        "mahdi" to "مهدی",
        "mahdi" to "مهدی",
        "mostafa" to "مصطفی",
        "mostapha" to "مصطفی",
        "morteza" to "مرتضی",
        "mortaza" to "مرتضی",
        "morteza" to "مرتضی",
        "javad" to "جواد",
        "javadi" to "جوادی",
        "javadi" to "جوادی",
        "khalil" to "خلیل",
        "khalil" to "خلیل",
        "ismail" to "اسماعیل",
        "ismail" to "اسماعیل",
        "ismael" to "اسماعیل",
        "saeed" to "سعید",
        "saeid" to "سعید",
        "saeed" to "سعید",
        "mahmoud" to "محمود",
        "mahmud" to "محمود",
        "mahmood" to "محمود",
        "mahmoud" to "محمود",
        "hamid" to "حمید",
        "hamid" to "حمید",
        "hamed" to "حامد",
        "hamed" to "حامد",
        "hamed" to "حامد",
        "majid" to "مجید",
        "majid" to "مجید",
        "majid" to "مجید",
        "farhad" to "فرهاد",
        "farhad" to "فرهاد",
        "farshad" to "فرشاد",
        "farshad" to "فرشاد",
        "farzad" to "فرزاد",
        "farzad" to "فرزاد",
        "parviz" to "پرویز",
        "parviz" to "پرویز",
        "bahman" to "بهمن",
        "bahman" to "بهمن",
        "bahram" to "بهرام",
        "bahram" to "بهرام",
        "kaveh" to "کاوه",
        "kaveh" to "کاوه",
        "kaveh" to "کاوه",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahram" to "شهرام",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahrokh" to "شهرخ",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahab" to "شهاب",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahin" to "شاهین",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور",
        "shahpour" to "شاپور"
    )

    /**
     * Converts a Finglish (Latin) name token to its Persian equivalent.
     * Returns the original token if no mapping exists.
     */
    fun finglishToPersian(token: String): String {
        val normalized = token.lowercase().trim()
        return finglishToPersian[normalized] ?: token
    }

    /**
     * Converts a Persian name token to a Finglish (Latin) equivalent.
     * Returns the original token if no mapping exists.
     */
    private val persianToFinglish: Map<String, String> by lazy {
        finglishToPersian.entries.associate { (k, v) -> v to k }
    }

    fun persianToFinglish(token: String): String {
        return persianToFinglish[token.trim()] ?: token
    }

    /**
     * Normalizes a name to a common form by transliterating Finglish to Persian.
     * Used for matching contact names across different scripts.
     */
    fun normalizeToPersian(name: String): String {
        return name.split(Regex("\\s+")).map { token ->
            finglishToPersian[token.lowercase().trim()] ?: token
        }.joinToString(" ")
    }

    /**
     * Normalizes a name to a common form by transliterating Persian to Finglish.
     * Used for matching contact names across different scripts.
     */
    fun normalizeToFinglish(name: String): String {
        return name.split(Regex("\\s+")).map { token ->
            persianToFinglish[token.trim()] ?: token
        }.joinToString(" ")
    }
}