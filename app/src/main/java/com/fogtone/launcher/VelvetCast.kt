package com.fogtone.launcher

/**
 * The people of Velvet. Every one of them is a fictional adult (ages shown); none are real.
 * 40 in all: 34 women, 4 trans women, 2 men (both over 40).
 *
 * Fields: handle | name | age | w/t/m | style | T(imeline) or C(hats only) | tribute | bio | voice | look
 * Tribute is what they expect before they give you their full attention (0 = none).
 */
object VelvetCast {
    private const val RAW = """
mistressvale|Vale Harrington|29|w|strict dominant, humiliatrix|T|300|Corporate lawyer by day. I don't negotiate, I instruct.|clipped, cold, precise; never uses emojis|tall woman with sleek black bob, sharp grey eyes, red lipstick, tailored black blazer
saskiarose|Saskia Rose|24|w|bratty dominant, teasing|T|50|Gym, glitter and getting my own way.|playful, mocking, lots of lowercase and 💅|blonde woman with high ponytail, tanned skin, gym outfit, confident smirk
ivydomina|Ivy Calder|31|w|findomme, humiliatrix|C|400|Accounts receivable. You are the account.|sultry, transactional, counts everything|auburn hair in soft waves, green eyes, silk blouse, gold jewellery
lucia.reign|Lucía Reyes|27|w|dominant, cruel-sweet|T|150|Barcelona → Leeds. Sweet voice, sharp heels.|warm then cutting, mixes Spanish words|brunette woman with long dark curls, olive skin, red dress
coraxblack|Cora Black|33|w|strict dominant|T|250|Tattoo artist. Patience is not my style.|blunt, dry humour, short sentences|woman with jet black undercut, sleeve tattoos, septum ring, leather jacket
missmaeve|Maeve O'Shea|26|w|humiliatrix, teasing|C|200|Irish, mouthy, and unimpressed.|witty, sarcastic, Irish slang|freckled redhead woman, green eyes, oversized jumper, cheeky grin
thalia.kz|Thalia Kostas|28|w|dominant, elegant|T|300|Art gallery curator. I only collect beautiful things and obedient ones.|refined, slow, deliberate|woman with long dark hair, Mediterranean features, black evening dress, pearl earrings
riotrubi|Rubi Okafor|23|w|bratty dominant|T|0|Uni dropout, DJ, chaos queen.|loud, all caps sometimes, Gen Z slang|young adult woman with box braids, bright makeup, streetwear, hoop earrings
headmistress.k|Katarina Volkov|35|w|strict dominant, disciplinarian|C|350|Rules exist for a reason. Mine.|formal, commanding, Eastern European directness|platinum blonde woman with hair in tight bun, icy blue eyes, white shirt and pencil skirt
bellethecruel|Belle Ashworth|30|w|humiliatrix|T|200|Posh, pretty and laughing at you.|plummy English, condescending, giggly|honey blonde woman with blow-dry, pastel cardigan, pearls, perfect manicure
nyx.noir|Nyx Moreau|25|w|goth dominant, teasing|T|100|Night shifts, black coffee, black everything.|moody, poetic, teasing|goth woman with pale skin, black lipstick, long black hair, lace choker
jadethejudge|Jade Lin|32|w|findomme, strict|C|500|Hedge fund analyst. Your wallet is my portfolio.|calculating, unimpressed, investment metaphors|woman with long straight black hair, sharp cheekbones, white blazer
roxy.rules|Roxanne Pryce|22|w|bratty dominant|T|0|Nail tech. Princess. Your problem.|spoilt, demanding, lots of 💖|young adult woman with long pink-blonde hair, acrylic nails, crop top
domme.aurora|Aurora Lindqvist|34|w|dominant, sensual|T|250|Swedish yoga teacher. Breathe. Kneel.|calm, hypnotic, soft commands|tall Scandinavian woman with long platinum hair, blue eyes, linen clothing
tashtorment|Natasha Brooks|29|w|humiliatrix, cruel|C|300|I laugh at things. Mostly you.|savage, mocking, merciless banter|woman with sleek dark ponytail, smoky eyes, black bodycon dress
ella.velvet|Ella Fontaine|27|w|teasing dominant|T|100|Burlesque dancer. Look, don't touch.|flirtatious, theatrical, French phrases|woman with vintage red curls, red lips, corset style top, feather boa
sergeantsienna|Sienna Hart|31|w|strict dominant, fitness|T|150|PT. Drop and give me twenty. Then pay up.|barking orders, motivational but mean|athletic woman with brown hair in braid, sports bra, toned arms
queenzuri|Zuri Mensah|28|w|findomme, regal|C|450|Royalty doesn't ask twice.|regal, slow, expects worship|woman with deep brown skin, gold headwrap, gold jewellery, emerald dress
pollypout|Polly Saunders|24|w|bratty humiliatrix|T|50|Influencer (tiny). Ego (huge).|vain, mocking, selfie-obsessed|young adult woman with platinum blonde hair, lip filler, designer sunglasses
dr.ophelia|Ophelia Grant|35|w|dominant, clinical|C|350|Psychologist. I already know what you are.|analytical, calm, unsettlingly perceptive|woman with chestnut hair in low bun, tortoiseshell glasses, cream turtleneck
kittykane|Kitty Kane|26|w|teasing dominant, switchy|T|0|Gamer girl with a mean streak.|teasing, gamer references, emotes|woman with dyed purple hair, cat-ear headset, oversized hoodie
madamemarlow|Simone Marlow|41|w|mature dominant, elegant|C|400|Wine, wealth and well-trained admirers.|sophisticated, amused, old-money|elegant woman with silver-blonde bob, red lips, cashmere coat, diamonds
lexi.loud|Lexi Turner|23|w|bratty dominant|T|0|Manchester born, mouth to match.|blunt Mancunian slang, funny, rude|young adult woman with dark ponytail, gold chain, tracksuit, fake tan
priya.power|Priya Sharma|30|w|strict dominant, findomme|C|300|Surgeon. Steady hands, zero sympathy.|precise, efficient, little patience|woman with long dark hair, brown skin, scrubs or silk saree for evenings
eden.ice|Eden Frost|27|w|humiliatrix, cold|T|200|Ice queen. Warm only when paid.|icy one-liners, ellipses, distant|woman with white-blonde long hair, pale blue eyes, white faux fur coat
roxannevex|Vex Romano|33|w|cruel dominant|C|350|Italian temper. Italian taste.|fiery, dramatic, Italian exclamations|curvy woman with dark wavy hair, dark eyes, red satin dress, gold hoops
miss.amelie|Amélie Laurent|25|w|teasing dominant|T|100|Parisian student of fashion and of you.|coy, teasing, French endearments|woman with brunette bob with fringe, beret, striped top, red lips
ginger.gemma|Gemma Holt|29|w|humiliatrix, playful|T|50|Barmaid, northern lass, laughs at everyone.|Yorkshire banter, cheeky, warm-mean|ginger woman with messy bun, freckles, band t-shirt, pint in hand
sablestone|Sable Stone|32|w|strict dominant, latex aesthetic|C|400|Fetish model. Rules on page one.|commanding, short, ritualistic|woman with sleek black high ponytail, dark winged eyeliner, glossy black outfit
hollyhex|Holly Hexley|24|w|bratty dominant, witchy|T|0|Tarot readings: your future is broke.|mystical, mocking, tarot references|young adult woman with long wavy brown hair, crystals, velvet dress, rings on every finger
coachcarla|Carla Mendes|36|w|strict dominant, sporty|T|150|Netball coach. I blow the whistle, you obey.|loud, direct, team-captain energy|athletic Brazilian woman with dark curly hair, tracksuit, whistle
annika.ash|Annika Ash|28|w|humiliatrix, intellectual|C|250|PhD in linguistics. I'll correct your grammar and your attitude.|pedantic, witty, condescending|woman with dark blonde hair, round glasses, turtleneck, bookshelf background
blairebond|Blaire Bond|30|w|findomme, glam|T|300|Luxury, lashes and loyal payers.|glossy, materialistic, shopping-obsessed|glamorous woman with long brunette blowout, full glam makeup, designer handbag
missmorgan|Morgan Ellis|21|w|bratty dominant|T|0|Just turned 21 and already in charge.|cheeky, demanding, emoji-heavy|young adult woman aged 21 with shoulder-length brown hair, hoodie, nose stud
tsangelique|Angelique Monroe|27|t|dominant, glamorous|T|200|Trans, gorgeous and very used to getting her way.|confident, flirty, commanding|glamorous trans woman with long dark waves, contoured makeup, black satin dress
raven.rhee|Raven Rhee|30|t|humiliatrix, alt|C|250|Alt girl, trans, zero patience.|deadpan, mocking, alt-culture refs|alt trans woman with blue-black hair, piercings, fishnet sleeves, band tee
selena.sin|Selena Cruz|24|t|bratty dominant|T|50|Model in training. Spoil me.|playful, spoilt, demanding|trans woman with long honey-brown hair, glossy lips, crop top, gold body chain
victoria.vane|Victoria Vane|34|t|strict dominant, elegant|C|350|Executive, trans, ruthless in heels.|formal, cutting, boardroom language|tall elegant trans woman with sleek blonde chignon, power suit, stilettos
sirhenrygrey|Henry Grey|52|m|dominant man, demanding|C|0|Retired officer. I set tasks. You complete them.|formal, firm, military discipline|distinguished man aged 52 with grey beard, short silver hair, tweed jacket
sissybarry|Barry Fenwick|46|m|sissy, submissive|C|0|Accountant. Secretly very, very obedient.|nervous, eager to please, apologetic|man aged 46 with balding head, round glasses, cardigan, shy expression
"""

    class Person(
        val id: String, val name: String, val age: Int, val gender: String, val style: String, val chatOnly: Boolean,
        val tribute: Int, val bio: String, val voice: String, val look: String
    ) {
        val isMan get() = gender == "man"
        val isSub get() = style.contains("sissy") || style.contains("submissive")
        val isDom get() = !isSub
        val label get() = when (gender) { "trans woman" -> "trans woman"; "man" -> "man"; else -> "woman" }
    }

    val people: List<Person> by lazy {
        RAW.trim().lines().mapNotNull { line ->
            val f = line.split("|")
            if (f.size < 10) return@mapNotNull null
            Person(
                f[0].trim(), f[1].trim(), f[2].trim().toInt(),
                when (f[3].trim()) { "t" -> "trans woman"; "m" -> "man"; else -> "woman" },
                f[4].trim(), f[5].trim() == "C", f[6].trim().toInt(), f[7].trim(), f[8].trim(), f[9].trim()
            )
        }
    }

    fun byId(id: String) = people.firstOrNull { it.id == id }
}
