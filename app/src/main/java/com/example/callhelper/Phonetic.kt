package com.example.callhelper

import android.icu.text.Transliterator
import android.os.Build

/**
 * "Say it like": spells a foreign sentence the way an English speaker would read it out.
 * German: "Hallo, ich möchte" -> "HAHL-oh, ikh MERKH-tuh". A guide, not a phonetics textbook.
 *
 * Rules are tried top to bottom at each position of the lower-case word. The right side is a list of sounds:
 * plain = consonant, =x consonant that closes the syllable before it, *x vowel, ~x weak vowel (never
 * stressed), !x vowel that takes the stress, - nothing.
 */
object Phonetic {
    const val KEY = "y = my · ay = day · ow = now · oy = boy · oo = food · ew = few, lips rounded · uh = the · kh = ch in loch · zh = s in pleasure. Say CAPITALS a little louder."

    private const val DE_WORDS = "ich=ikh mich=mikh dich=dikh sich=zikh nicht=nikht möchte=MERKH-tuh möchten=MERKH-ten für=fewr uhr=oor der=dair er=air wer=vair den=dayn dem=daym es=ess ist=ist bis=biss was=vahss das=dahss an=ahn am=ahm hat=haht mit=mit im=im in=in um=oom zum=tsoom zu=tsoo von=fon vom=fom ob=op weg=vek ihr=eer ihre=EE-ruh ihren=EE-ren ihrer=EE-rer ihnen=EE-nen sie=zee wir=veer mir=meer hier=heer vier=feer viele=FEE-luh vielen=FEE-len viel=feel vielleicht=fee-LYKHT personen=per-ZOH-nen person=per-ZOHN termin=tair-MEEN hallo=HAH-loh okay=oh-KAY app=ep restaurant=ress-toh-RAHNG adresse=ah-DRESS-uh allergie=ah-lair-GEE information=in-for-mah-TSYOHN telefon=tay-lay-FOHN telefonnummer=tay-lay-FOHN-noom-er problem=proh-BLAYM name=NAH-muh namen=NAH-men wäre=VAIR-uh und=oont eine=EYE-nuh einen=EYE-nen einem=EYE-nem einer=EYE-ner ein=eyen eins=eyenss wie=vee ja=yah nein=nyn bitte=BIT-uh danke=DAHNG-kuh dank=dahngk heute=HOY-tuh haben=HAH-ben etwas=ET-vahss können=KERN-en könnten=KERN-ten würde=VEWR-duh wiederholen=vee-der-HOH-len wiedersehen=VEE-der-zay-en auf=owf aus=owss gegen=GAY-gen geben=GAY-ben gehen=GAY-en geht=gayt e-mail=EE-mayl doktor=DOK-tor arzt=ahrtst notfall=NOHT-fahl geburtsdatum=guh-BOORTS-dah-toom vor=for voraus=for-OWSS reservieren=ray-zer-VEE-ren reserviert=ray-zer-VEERT reservierung=ray-zer-VEE-roong gerne=GAIR-nuh gern=gairn werden=VAIR-den perfekt=per-FEKT details=day-TYSS lebensmittelallergie=LAY-bens-mit-el-ah-lair-GEE elf=elf zwölf=tsverlf zwanzig=TSVAHN-tsikh dreißig=DRY-sikh vierzig=FEER-tsikh fünfzig=FEWNF-tsikh sechzig=ZEKH-tsikh siebzig=ZEEP-tsikh achtzig=AHKH-tsikh neunzig=NOYN-tsikh null=nool hundert=HOON-dert sechzehn=ZEKH-tsayn siebzehn=ZEEP-tsayn zwei=tsvy drei=dry fünf=fewnf sechs=zekhs sieben=ZEE-ben acht=ahkht neun=noyn zehn=tsayn"
    private const val DE = """
        ^über => *ew b ~er
        ^(?:be|ge)(?=[^aeiouäöüyh]+(?!e(?:n|r|t|l|s|rn|ln)?$)[aeiouäöüy]) => PREFIX
        ^ver(?=.{3}) => f ~er
        ^zer(?=.{3}) => ts ~er
        ^er(?=[^aeiouäöür].{2}) => ~er
        ^ent(?=.{3}) => ~ent
        tion => ts y !oh
        ier(?=(?:en|t|te|ung|bar)$) => !eer
        tzt$ => tst
        sch => sh
        tsch => ch
        chs => ks
        ch => kh
        ck => =k
        ph => f
        pf => pf
        qu => k v
        ß => ss
        tz => =ts
        ^st => sh t
        ^sp => sh p
        ss => =ss
        s(?=[aeiouäöüy]) => z
        s => s
        z => ts
        th => t
        v => f
        w => v
        j => y
        nk => ng k
        ng => =ng
        dt => t
        b(?=$|s|t) => p
        d(?=$|s) => t
        ig$ => ~ikh
        g(?=$|s$|t$) => k
        bb => =b
        dd => =d
        ff => =f
        gg => =g
        ll => =l
        mm => =m
        nn => =n
        pp => =p
        rr => =r
        tt => =t
        (?<=[aeiouäöüy])h(?![aeiouäöüy]) => -
        (?<=[aeiouäöü])h(?=en?$) => -
        äu|eu => *oy
        ei|ai|ey|ay => *ai
        au => *ow
        ie => *ee
        aa|ah => *ah
        ee(?!u) => *ay
        oo|oh => *oh
        eh => *ay
        ih => *ee
        uh => *oo
        (?<=.[^aeiouäöü])er$ => ~er
        (?<=.[^aeiouäöü])ern$ => ~ern
        (?<=.)e$ => ~uh
        (?<=.)e(?=(?:n|m|l|s|t|st|nd|ns)$) => ~e
        äh => *ay
        ä(?=[^aeiouäöüy][aeiouäöüy]) => *ay
        ä => *e
        öh?|oe => *er
        üh?|y => *ew
        a => *ah
        e(?=[^aeiouäöüyx][aeiouäöüy]) => *ay
        e => *e
        i => *i
        o(?=[^aeiouäöüyx][aeiouäöüy]) => *oh
        o => *o
        u => *oo
        c => k
        x => ks
    """
    private const val ES_WORDS = "y=ee muy=mwee hay=eye el=el la=lah un=oon una=OO-nah"
    private const val ES = """
        ch => ch
        ll => y
        rr => rr
        ñ => ny
        qu => k
        gu(?=[eiéí]) => g
        gü => gw
        c(?=[eiéí]) => th
        z => th
        g(?=[eiéí]) => h
        j => h
        h => -
        v => b
        x => ks
        ái|áy => !ai
        ai|ay(?![aeiouáéíóú]) => *ai
        éi => !ay
        ei|ey => *ay
        oi|oy => *oy
        au => *ow
        ió => y !oh
        i(?=[aeoáéó]) => y
        u(?=[aeioáéíó]) => w
        á => !ah
        é => !eh
        í => !ee
        ó => !oh
        ú => !oo
        a => *ah
        e => *eh
        i => *ee
        o => *oh
        u|ü => *oo
        y => y
        c => k
    """
    private const val IT_WORDS = "e=eh è=eh il=eel un=oon una=OO-nah che=keh chi=kee ho=oh ha=ah hanno=AHN-noh grazie=GRAH-tsyeh prenotare=preh-noh-TAH-reh tavolo=TAH-voh-loh vorrei=vohr-RAY"
    private const val IT = """
        gli(?=[aeou]) => ly
        gli => ly *ee
        gn => ny
        sci(?=[aou]) => sh
        sc(?=[eièé]) => sh
        cch => k
        ch => k
        gh => g
        cci(?=[aou]) => ch
        cc(?=[eièé]) => ch
        ci(?=[aou]) => ch
        c(?=[eièé]) => ch
        ggi(?=[aou]) => j
        gg(?=[eièé]) => j
        gi(?=[aou]) => j
        g(?=[eièé]) => j
        qu => kw
        zz => =t ts
        z => ts
        h => -
        (?<=[aeiou])s(?=[aeiou]) => z
        bb => =b b
        dd => =d d
        ff => =f f
        ll => =l l
        mm => =m m
        nn => =n n
        pp => =p p
        rr => =r r
        ss => =s s
        tt => =t t
        vv => =v v
        cc => =k k
        à => !ah
        è => !eh
        é => !ay
        ì => !ee
        ò => !oh
        ù => !oo
        ai => *ai
        ei => *ay
        oi => *oy
        au => *ow
        i(?=[aeouàèéòù]) => y
        u(?=[aeioàèéìò]) => w
        a => *ah
        e => *eh
        i => *ee
        o => *oh
        u => *oo
        j => y
        c => k
        x => ks
    """
    private const val PL_WORDS = "w=v z=z i=ee się=sheh o=aw"
    private const val PL = """
        szcz => shch
        sz => sh
        cz => ch
        dż|dź|drz => j
        dzi(?=[aeouąęó]) => j
        dzi => j *ee
        dz => dz
        rz|ż => zh
        ch => kh
        si(?=[aeouąęó]) => sh
        si => sh *ee
        ś => sh
        ci(?=[aeouąęó]) => ch
        ci => ch *ee
        ć => ch
        zi(?=[aeouąęó]) => zh
        zi => zh *ee
        ź => zh
        ni(?=[aeouąęó]) => ny
        ń => n
        ł => w
        w$ => f
        w(?=[ptkscfhćś]) => f
        w => v
        c => ts
        j => y
        ą(?=[pb]) => *om
        ą => *on
        ę$ => *eh
        ę(?=[pb]) => *em
        ę => *en
        i(?=[aeouó]) => y
        ó|u => *oo
        y => *ih
        a => *ah
        e => *eh
        i => *ee
        o => *aw
        b$ => p
        d$ => t
        g$ => k
        z$ => s
    """
    private const val TR_WORDS = "ve=veh"
    private const val TR = """
        ç => ch
        c => j
        ş => sh
        ğ => -
        j => zh
        ı => *uh
        ö => *er
        ü => *ew
        ay(?![aeıioöuüâ]) => *ai
        ey(?![aeıioöuüâ]) => *ay
        a|â => *ah
        e => *eh
        i => *ee
        o => *oh
        u => *oo
    """
    private const val FR_WORDS = "je=zhuh le=luh de=duh ne=nuh me=muh te=tuh se=suh que=kuh ce=suh les=lay des=day mes=may et=ay est=eh un=uhn une=ewn à=ah au=oh deux=duh trois=trwah pour=poor merci=mair-SEE monsieur=muh-SYUH vous=voo nous=noo avez=ah-VAY plaît=pleh s'il=seel oui=wee bien=byen rendez-vous=ron-day-VOO bonjour=bon-ZHOOR bonsoir=bon-SWAHR voudrais=voo-DREH suis=swee huit=weet heures=er heure=er personnes=pair-SON c'est=seh ai=ay j'ai=zhay table=TAH-bluh quatre=KAH-truh"
    private const val FR = """
        eaux?|aux?$|au => *oh
        oin => w *an
        oi[sxt]?$ => w *ah
        oî|oi => w *ah
        oû|ou[sxt]?$|ou => *oo
        œu|eu[xs]?$|eu => *uh
        tion => s y *on
        aill|ail => *ai
        eill|eil => *ay
        ill(?=e) => *ee y
        ien => y *an
        ain|ein|in(?![aeiouyéèêhn])|im(?=[pb])|yn => *an
        an(?![aeiouyéèên])|en(?![aeiouyéèênt])|en(?=t.)|am(?=[pb])|em(?=[pb]) => *on
        on(?![aeiouyéèên])|om(?=[pb]) => *on
        un(?![aeiouyéèên]) => *uhn
        ai[st]?$|aî|ai|ei|ê|è|ë => *eh
        ées?$|é => *ay
        (?<=..)(?:er|ez)$ => *ay
        (?<=m)ent$ => *on
        (?<=.)es?$ => -
        gn => ny
        ch => sh
        ph => f
        th => t
        qu => k
        ç => s
        c(?=[eiyéèê]) => s
        ge(?=[ao]) => zh
        g(?=[eiyéèê]) => zh
        gu(?=[eiéè]) => g
        j => zh
        h => -
        (?<=[aeiouyéè])s(?=[aeiouyéè]) => z
        ss => s
        ll => l
        mm => m
        nn => n
        pp => p
        rr => r
        tt => t
        ff => f
        (?<=.)(?:[dtxzsp]|ts|ds|ps)$ => -
        a|à|â => *ah
        e(?=[^aeiouyéèê]{2}) => *eh
        e => *uh
        i|î|ï|y => *ee
        o|ô => *oh
        u|û|ù => *ew
        c => k
        x => ks
        w => w
    """
    private const val PT_WORDS = "e=ee é=eh o=oo a=ah os=oosh as=ahsh um=oong uma=OO-mah não=nowng sim=seeng muito=MWEENG-too obrigado=oh-bree-GAH-doo obrigada=oh-bree-GAH-dah"
    private const val PT = """
        ões => !oyngsh
        ão => !owng
        õe => !oyng
        ã => !ang
        lh => ly
        nh => ny
        ch => sh
        ç => s
        c(?=[eiéêí]) => s
        qu(?=[eiéêí]) => k
        qu => kw
        gu(?=[eiéêí]) => g
        g(?=[eiéêí]) => zh
        j => zh
        ^x|x => sh
        rr|^r => h
        ss => s
        h => -
        (?<=[aeiouáéíóúâêô])s(?=[aeiouáéíóúâêô]) => z
        s$|s(?=[ptcfq]) => sh
        z$ => sh
        ou => *oh
        ei => *ay
        ai => *ai
        oi => *oy
        au => *ow
        em$ => *ayng
        am$ => *owng
        im$ => *eeng
        á|â|à => !ah
        é => !eh
        ê => !ay
        í => !ee
        ó => !o
        ô => !oh
        ú => !oo
        o$ => *oo
        e$ => *ee
        a => *ah
        e => *eh
        i(?=[aeou]) => y
        i => *ee
        o => *oh
        u => *oo
        c => k
    """
    private const val NL_WORDS = "ik=ik een=uhn het=uht de=duh u=ew ja=yah nee=nay en=en van=fahn dat=daht wat=vaht hallo=HAH-loh goedenavond=khoo-den-AH-font bedankt=buh-DAHNKT dank=dahnk graag=khrahkh tafel=TAH-fel personen=per-SOH-nen reserveren=ray-zer-VAY-ren naam=nahm"
    private const val NL = """
        sch(?=[aeiou]) => s kh
        isch$ => *ees
        ch|gg|g => kh
        ij|ei => *ay
        ui => *ow
        ou|au => *ow
        oe => *oo
        ie => *ee
        eu => *er
        aa => *ah
        ee => *ay
        oo => *oh
        uu => *ew
        ^(?:be|ge)(?=[^aeiou]+[aeiou]) => PREFIX
        (?<=.)en$ => ~uhn
        (?<=.)e$ => ~uh
        (?<=.)er$ => ~er
        (?<=.)el$ => ~el
        ng => =ng
        nk => ng k
        sj => sh
        tj => ch
        j => y
        w => v
        v => f
        d$ => t
        b$ => p
        kk => =k
        ll => =l
        mm => =m
        nn => =n
        pp => =p
        rr => =r
        ss => =s
        tt => =t
        a => *ah
        e(?=[^aeiou][aeiou]) => *ay
        e => *e
        i => *i
        o(?=[^aeiou][aeiou]) => *oh
        o => *o
        u(?=[^aeiou][aeiou]) => *ew
        u => *uh
        c => k
    """

    private enum class Stress { FIRST, SPANISH, SECOND_LAST, LAST, NONE }
    private class Rules(raw: String, words: String, val stress: Stress) {
        val words = words.split(" ").associate { it.substringBeforeLast("=") to it.substringAfterLast("=") }
        val rules = raw.lines().filter { "=>" in it }.map { l -> Regex(l.substringBefore("=>").trim()) to l.substringAfter("=>").trim().split(" ") }
    }
    private val table by lazy {
        mapOf(
            "de" to Rules(DE, DE_WORDS, Stress.FIRST), "es" to Rules(ES, ES_WORDS, Stress.SPANISH),
            "it" to Rules(IT, IT_WORDS, Stress.SECOND_LAST), "pl" to Rules(PL, PL_WORDS, Stress.SECOND_LAST),
            "tr" to Rules(TR, TR_WORDS, Stress.NONE), "fr" to Rules(FR, FR_WORDS, Stress.LAST),
            "pt" to Rules(PT, PT_WORDS, Stress.SPANISH), "nl" to Rules(NL, NL_WORDS, Stress.FIRST),
        )
    }
    /** Other alphabets: Android can write these in Latin letters. Japanese, Arabic and Hebrew come out wrong, so they are left out. */
    private val romanise = setOf("ru", "uk", "be", "bg", "mk", "el", "zh", "ko", "hi", "mr", "bn", "gu", "kn", "ta", "te", "th", "ka")

    fun available(code: String) = code in table || (code in romanise && Build.VERSION.SDK_INT >= 29)

    fun of(text: String, code: String): String? {
        val r = table[code] ?: return if (code in romanise && Build.VERSION.SDK_INT >= 29)
            runCatching { Transliterator.getInstance("Any-Latin").transliterate(text) }.getOrNull()?.takeIf { it != text } else null
        return Regex("[\\p{L}]+(?:['’][\\p{L}]+)*(?:-[\\p{L}]+(?:['’][\\p{L}]+)*)*").replace(if (code == "de") germanNumbers(text) else text) { m ->
            val w = m.value.lowercase().replace('’', '\'')
            r.words[w] ?: w.split("-").joinToString("-") { p -> r.words[p] ?: p.split("'").joinToString("") { word(it, r) } }
        }
    }

    /** "um 19:30 Uhr" -> "um neunzehn Uhr dreißig", so that numbers can be read out too. */
    private fun germanNumbers(text: String): String {
        val ones = "null eins zwei drei vier fünf sechs sieben acht neun zehn elf zwölf".split(" ")
        val tens = "zwanzig dreißig vierzig fünfzig sechzig siebzig achtzig neunzig".split(" ")
        fun say(n: Int): String = when {
            n <= 12 -> ones[n]
            n == 16 -> "sechzehn"; n == 17 -> "siebzehn"
            n < 20 -> ones[n - 10] + "-zehn"
            n % 10 == 0 -> tens[n / 10 - 2]
            else -> (if (n % 10 == 1) "ein" else ones[n % 10]) + "-und-" + tens[n / 10 - 2]
        }
        return Regex("(\\d{1,2})[:.](\\d{2})(?: Uhr)?(?!\\d)|\\d+").replace(text) { m ->
            val (h, min) = m.destructured
            when {
                h.isNotEmpty() -> say(h.toInt()).replace("eins", "ein") + " Uhr" + if (min == "00") "" else " " + say(min.toInt())
                m.value.length <= 2 && !m.value.startsWith("0") -> say(m.value.toInt())
                else -> m.value.map { ones[it - '0'] }.joinToString(" ")
            }
        }
    }

    private class Sound(val s: String, val kind: Char)

    private fun word(w: String, r: Rules): String {
        val sounds = mutableListOf<Sound>()
        var i = 0
        while (i < w.length) {
            val hit = r.rules.firstNotNullOfOrNull { (re, out) -> re.matchAt(w, i)?.takeIf { it.value.isNotEmpty() }?.let { it to out } }
            if (hit == null) { sounds += Sound(w[i].toString(), 'c'); i++; continue }
            i += hit.first.value.length
            if (hit.second == listOf("PREFIX")) { sounds += Sound(hit.first.value.take(1).let { if (r === table["nl"] && it == "g") "kh" else it }, 'c'); sounds += Sound("uh", '~'); continue }
            for (t in hit.second) when {
                t == "-" -> {}
                t[0] in "*~!=" -> sounds += Sound(t.drop(1), t[0])
                else -> sounds += Sound(t, 'c')
            }
        }
        // "ai" on the page looks like "ay", so write it as "my" after a consonant and "eye" on its own.
        for (k in sounds.indices) if (sounds[k].s == "ai") sounds[k] = Sound(if (k > 0 && sounds[k - 1].kind in "c=" && sounds[k - 1].s != "y") "y" else "eye", sounds[k].kind)
        val vowels = sounds.indices.filter { sounds[it].kind in "*~!" }
        if (vowels.size < 2) return sounds.joinToString("") { it.s }

        // Where each syllable starts: one consonant (or a pair that is easy to say) goes with the vowel after it.
        val starts = mutableListOf(0)
        for ((a, b) in vowels.zipWithNext()) {
            val between = (a + 1 until b).toList()
            val free = between.filter { sounds[it].kind != '=' && between.none { k -> k > it && sounds[k].kind == '=' } }
            starts += when {
                free.isEmpty() -> b
                free.size >= 2 && sounds[free.last()].s in setOf("r", "l", "w", "y") && sounds[free[free.size - 2]].s !in setOf("r", "l", "n", "m", "w", "y", "ng") -> free[free.size - 2]
                else -> free.last()
            }
        }
        val syll = starts.mapIndexed { n, s -> sounds.subList(s, starts.getOrElse(n + 1) { sounds.size }).joinToString("") { it.s } }
        val forced = vowels.indexOfFirst { sounds[it].kind == '!' }
        val stressed = when {
            r.stress == Stress.NONE -> -1
            forced >= 0 -> forced
            r.stress == Stress.FIRST -> vowels.indexOfFirst { sounds[it].kind == '*' }
            r.stress == Stress.SECOND_LAST -> syll.size - 2
            r.stress == Stress.LAST -> syll.size - 1
            else -> if (w.last() in "aeons") syll.size - 2 else syll.size - 1
        }
        return syll.mapIndexed { n, s -> if (n == stressed) s.uppercase() else s }.joinToString("-")
    }
}
