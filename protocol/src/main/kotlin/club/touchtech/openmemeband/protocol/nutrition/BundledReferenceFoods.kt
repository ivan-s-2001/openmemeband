package club.touchtech.openmemeband.protocol.nutrition

/**
 * Small offline reference only: typical values per 100 g, not manufacturer labels.
 * Source: https://stebi.me/ru/atviri-duomenys and https://stebi.me/en/atviri-duomenys
 * CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/), downloaded 2026-12-22.
 * TSV retains original source identifiers, names, kcal, protein, fat, carbs and fibre;
 * omitted other fields and changed the file format only. Live data supersedes matching IDs.
 *
 * Source JSON SHA-256:
 * ru: 94a3c25414f7b53b5c5420aa2c546b353926dcfe0922edc3143e864d5c7a818a
 * en: 2370ce07cf8a24d433d4a5a0cccad0244a08a8c76b43723bcdad96ceb62b1012
 */
public fun bundledReferenceFoods(language: String): List<CatalogFoodDraft> =
    if (language.startsWith("ru", ignoreCase = true)) russianFoods else englishFoods

private fun decodeBundled(tsv: String): List<CatalogFoodDraft> = tsv.lineSequence().filter(String::isNotBlank).mapNotNull { line ->
    val v = line.split('\t')
    if (v.size != 7) null
    else stebiFoodDraft(mapOf(
        "slug" to v[0], "name" to v[1], "kcal" to v[2], "protein_g" to v[3],
        "fat_g" to v[4], "carbs_g" to v[5], "fibre_g" to v[6],
    ))
}.toList()

private val russianFoods by lazy { decodeBundled(russianSnapshot) }
private val englishFoods by lazy { decodeBundled(englishSnapshot) }

private val russianSnapshot = """
kiausinis	Яйцо	143	12.6	9.5	0.7	0
virtas-kiausinis	Варёное яйцо	155	12.6	10.6	1.1	0
keptas-kiausinis	Жареное яйцо (глазунья)	196	13.6	15.3	0.8	0
kiausinio-baltymas	Яичный белок	52	10.9	0.2	0.7	0
omletas	Омлет	154	10.6	11.7	0.6	0
plakta-kiausiniene	Яичница-болтунья	149	10	11	1.6	0
pienas-2-5	Молоко 2,5 %	52	3.2	2.5	4.7	0
pienas-1	Молоко 1 %	42	3.4	1	5	0
kefyras	Кефир 2,5 %	51	3	2.5	4	0
rugpienis	Простокваша	55	3	2.5	4.3	0
geriamasis-jogurtas	Питьевой йогурт	75	2.8	2	11	0
naturalus-jogurtas	Натуральный йогурт 2,5 %	60	3.8	2.5	4.7	0
graikiskas-jogurtas	Греческий йогурт 2 %	73	9.9	2	3.9	0
vaisinis-jogurtas	Фруктовый йогурт	95	3	2.2	15	0.2
varske-9	Творог 9 %	159	16.7	9	2	0
liesa-varske	Обезжиренный творог 0,5 %	77	16.5	0.5	1.8	0
grietine-20	Сметана 20 %	204	2.8	20	3.2	0
grietinele-10	Сливки 10 %	118	2.8	10	4	0
fermentinis-suris	Твёрдый сыр (типа гауда)	356	25	27.4	2.2	0
mocarela	Моцарелла	254	18	19	2.5	0
naminis-suris	Домашний творожный сыр	200	18	13	2.5	0
glaistytas-surelis	Глазированный сырок	398	8	26	33	0
sviestas	Сливочное масло 82 %	744	0.6	82	0.7	0
virti-ryziai	Варёный рис	130	2.7	0.3	27.8	0.4
virti-rudieji-ryziai	Варёный бурый рис	123	2.7	1	24	1.6
virti-grikiai	Варёная гречка	92	3.4	0.6	17.2	2.7
virti-makaronai	Варёные макароны	158	5.8	0.9	29.1	1.8
virtas-bulguras	Варёный булгур	83	3.1	0.2	14.1	4.5
virtas-kuskusas	Варёный кускус	112	3.8	0.2	21.8	1.4
virta-kinva	Варёная киноа	120	4.4	1.9	18.5	2.8
avizine-kose-vandeny	Овсяная каша на воде	71	2.5	1.5	10.3	1.7
avizine-kose-pienu	Овсяная каша на молоке	102	4.2	3	14	1.3
manu-kose	Манная каша на молоке	98	3	2.9	15	0.3
avizu-dribsniai	Овсяные хлопья	371	13.2	6.5	58	10
musli	Мюсли	355	10	6	60	7
granola	Гранола	452	10	18	60	6
kukuruzu-dribsniai	Кукурузные хлопья	378	7	0.9	84	3
rugine-duona	Ржаной хлеб	236	6.5	1.5	46	6.5
batonas	Белый хлеб (батон)	265	8.9	3.2	49	2.7
pilno-grudo-duona	Цельнозерновой хлеб	247	13	3.4	39	7
skrebutis	Тост	293	9	4	52	2.9
lavasas	Пшеничная тортилья	312	8.2	8	49	3.5
ryziu-traputis	Рисовые хлебцы	380	8	2.8	77	4.2
kruasanas	Круассан	406	8.2	21	43	2.6
sviestine-bandele	Сдобная булочка	340	8	11	52	2
virtos-bulves	Варёный картофель	87	1.9	0.1	18.2	1.8
bulviu-kose	Картофельное пюре	106	2	4	15.5	1.5
keptos-bulves	Запечённый картофель	149	2.5	5	23	2.2
bulvytes-fri	Картофель фри	312	3.4	15	37	3.8
bulviniai-blynai	Драники (картофельные блины)	207	4	11	22	2
zemaiciu-blynai	Жемайтийские блины с мясом	222	7	11.5	22	2
cepelinai	Цеппелины с мясом	179	6	7	22	1.8
kugelis	Кугелис (картофельная бабка)	189	5	9.5	20	1.8
vedarai	Ведарай (картофельная колбаса)	202	5	11.5	19	1.5
koldunai	Пельмени (варёные)	223	10	9	25	1.2
varskeciai	Сырники	218	12	9	22	0.6
varskes-apkepas	Творожная запеканка	170	13	6	16	0.3
blynai	Тонкие блины	228	6	10	28	0.9
lietiniai-su-mesa	Блинчики с мясом	199	9	9	20	1
kibinas	Кибинай с мясом	294	10	15.5	28	1.3
balandeliai	Голубцы	113	6	6	8	1.5
saltibarsciai	Холодный свекольник (шалтибарщай)	57	2.8	2.5	5.5	0.8
barsciai	Борщ	50	1.5	2	6	1.2
kopustu-sriuba	Щи	37	1.4	1.2	4.5	1.2
vistienos-sriuba	Куриный суп с лапшой	45	3	1.4	5	0.4
zirniu-sriuba	Гороховый суп	80	4.5	1.8	10	3
grybu-sriuba	Грибной суп	46	1.6	2	5	0.8
silke-pataluose	Сельдь под шубой	190	5	15	8	1.5
bulviu-misraine	Салат оливье	162	4	11.5	10	1.5
saltiena	Холодец	118	15	6	1	0
kepta-duona-cesnaku	Жареный хлеб с чесноком	388	7	21	40	5.5
skilandis	Скиландис	500	25	44	1	0
lasiniai	Сало	775	2.4	85	0	0
sakotis	Шакотис	428	7	22	50	0.8
tinginys	Тингинис (торт «Ленивец»)	473	6	25	55	2
spurga	Пончик	405	6	22	45	1.5
kuciukai	Кучюкай (печенье с маком)	395	9	8.5	72	3
aguonu-pienas	Маковое молоко	70	1.5	3.6	7.5	1.5
spanguoliu-kisielius	Клюквенный кисель	65	0.1	0	16	0.4
slyvu-kompotas	Компот из сухофруктов	45	0.2	0.1	11	0.5
meduolis	Пряник имбирный	410	4.5	9.5	77	2
kepta-vistienos-krutinele	Куриная грудка на гриле	160	31	3.6	0	0
vistienos-krutinele	Куриная грудка (сырая)	110	23	1.6	0	0
kepta-vistienos-slaunele	Запечённое куриное бедро (без кости)	207	26	11.5	0	0
kepta-kalakutiena	Запечённая индейка	150	29	3.5	0	0
kepta-antis	Жареная утка	337	19	28	0	0
jautienos-kepsnys	Говяжий стейк	216	27	12	0	0
kepta-malta-jautiena	Жареный говяжий фарш	248	26	16	0	0
karbonadas	Свиная отбивная	260	25	16	4	0.2
maltinis	Котлета	250	15	17	9	0.6
desreles	Сосиски	281	11	25	3	0
virta-desra	Варёная колбаса	263	12	23	2	0
rukyta-desra	Копчёная колбаса	452	22	40	1	0
virtas-kumpis	Варёная ветчина	118	19	4	1.5	0
kepta-sonine	Жареный бекон	532	37	42	1.4	0
kepta-lasisa	Запечённый лосось	206	22	13	0	0
kepta-menke	Запечённая треска	100	23	0.9	0	0
sudyta-silke	Солёная сельдь	215	19	15.5	0	0
tunas-savo-sultyse	Тунец в собственном соку	113	26	1	0	0
virtos-krevetes	Варёные креветки	99	24	0.3	0.2	0
tofu	Тофу	151	15.8	8.7	1.2	2.3
spagetai-bolonese	Спагетти болоньезе	154	7.5	5.5	18	1.5
plovas	Плов с курицей	172	8	6	21	1
trosinys	Рагу с мясом и овощами	112	7	5.5	8	1.5
grikiai-su-mesa	Гречка с мясом	154	9	6	15	2
makaronai-su-suriu	Макароны с сыром	194	8	8	22	1
pica	Пицца с ветчиной и сыром	253	11	9.5	30	2
kebabas	Шаурма	217	10	10.5	20	1.5
mesainis	Гамбургер	258	13	11	26	1.5
desrainis	Хот-дог	273	10	15	24	1
sumustinis-su-suriu	Бутерброд с маслом и сыром	332	13.5	17.8	29	1.5
sumustinis-su-kumpiu	Бутерброд с маслом и ветчиной	252	11.5	10	29	1.5
pomidoras	Помидор	18	0.9	0.2	2.7	1.2
agurkas	Огурец	15	0.7	0.1	3.1	0.5
morka	Морковь	41	0.9	0.2	6.8	2.8
paprika	Сладкий перец	31	1	0.3	3.9	2.1
svogunas	Лук репчатый	40	1.1	0.1	7.6	1.7
virti-brokoliai	Варёная брокколи	35	2.4	0.4	3.9	3.3
kopustai	Белокочанная капуста	25	1.3	0.1	3.3	2.5
rauginti-kopustai	Квашеная капуста	19	0.9	0.1	1.4	2.9
virti-burokeliai	Варёная свёкла	44	1.7	0.2	8	2
lapines-salotos	Листовой салат	15	1.4	0.2	1.6	1.3
spinatai	Шпинат	23	2.9	0.4	1.4	2.2
kepta-cukinija	Жареный кабачок	77	1.3	6	4	1.1
konservuoti-kukuruzai	Консервированная кукуруза	86	2.5	1.2	15	2.6
zalieji-zirneliai	Зелёный горошек	81	5.4	0.4	9.4	5.1
raudonosios-pupeles	Консервированная красная фасоль	109	7	0.6	16	6
juodosios-pupeles	Консервированная чёрная фасоль	132	8.9	0.5	15	8.7
virti-lesiai	Варёная чечевица	116	9	0.4	12.2	7.9
virti-avinzirniai	Варёный нут	164	8.9	2.6	19.8	7.6
humusas	Хумус	164	7.9	9.6	8.4	6
graikiskos-salotos	Греческий салат	116	3.5	9.5	3.5	1.2
cezario-salotos	Салат «Цезарь» с курицей	173	11	11.5	6	1
darzoviu-salotos	Овощной салат с маслом	75	1	6	3.5	1.3
obuolys	Яблоко	52	0.3	0.2	11.4	2.4
bananas	Банан	89	1.1	0.3	20.2	2.6
kriause	Груша	57	0.4	0.1	12.1	3.1
apelsinas	Апельсин	47	0.9	0.1	9.4	2.4
mandarinas	Мандарин	53	0.8	0.3	11.5	1.8
kivis	Киви	61	1.1	0.5	11.7	3
persikas	Персик	39	0.9	0.3	8	1.5
slyva	Слива	46	0.7	0.3	10	1.4
avokadas	Авокадо	160	2	14.7	1.8	6.7
vynuoges	Виноград	69	0.7	0.2	17.2	0.9
braskes	Клубника	32	0.7	0.3	5.7	2
melynes	Черника	57	0.7	0.3	12.1	2.4
avietes	Малина	52	1.2	0.7	5.4	6.5
arbuzas	Арбуз	30	0.6	0.2	7.2	0.4
ananasas	Ананас	50	0.5	0.1	11.7	1.4
mangas	Манго	60	0.8	0.4	13.4	1.6
datules	Финики	282	2.5	0.4	67	8
razinos	Изюм	299	3.1	0.5	75.5	3.7
graikiniai-riesutai	Грецкие орехи	654	15.2	65.2	7	6.7
migdolai	Миндаль	579	21.2	49.9	9.1	12.5
lazdyno-riesutai	Фундук	628	15	60.8	7	9.7
zemes-riesutai	Жареный арахис	585	24	49.7	13	8
anakardziai	Кешью	553	18.2	43.9	27	3.3
saulegrazos	Семечки подсолнечника	584	20.8	51.5	11.4	8.6
moliugu-seklos	Тыквенные семечки	559	30.2	49	4.7	6
linu-semenys	Семена льна	534	18.3	42.2	1.6	27.3
zemes-riesutu-sviestas	Арахисовая паста	600	25	50	14	6
sokoladinis-kremas	Шоколадно-ореховая паста	539	6.3	30.9	57.5	3.4
saulegrazu-aliejus	Подсолнечное масло	884	0	100	0	0
alyvuogiu-aliejus	Оливковое масло	884	0	100	0	0
majonezas	Майонез 67 %	615	1	67	2	0
kecupas	Кетчуп	110	1.2	0.1	26	0.3
garstycios	Горчица	68	4.4	4	1.9	3.3
cukrus	Сахар	400	0	0	100	0
medus	Мёд	304	0.3	0	82.2	0.2
uogiene	Варенье (джем)	244	0.4	0.1	60	1
vanduo	Вода	0	0	0	0	0
juoda-kava	Чёрный кофе	1	0.1	0	0	0
kava-su-pienu	Кофе с молоком	11	0.7	0.5	1	0
kava-su-pienu-cukrumi	Кофе с молоком и сахаром	19	0.7	0.5	3	0
kapucinas	Капучино	39	2	2	3.2	0
latte	Латте	42	2.3	2	3.6	0
arbata	Чай без сахара	1	0	0	0.2	0
arbata-su-cukrumi	Чай с сахаром	16	0	0	4	0
kakava	Какао на молоке	79	3.5	2.4	10.5	0.8
apelsinu-sultys	Апельсиновый сок	45	0.7	0.2	10.4	0.2
obuoliu-sultys	Яблочный сок	46	0.1	0.1	11.2	0.2
kola	Кола	42	0	0	10.6	0
kola-be-cukraus	Кола без сахара	0.3	0	0	0	0
gira	Квас	27	0.2	0	6.5	0
aviziu-gerimas	Овсяный напиток	46	1	1.5	6.7	0.8
baltyminis-kokteilis	Протеиновый коктейль на воде	37	7.3	0.5	1	0
bulviu-traskuciai	Картофельные чипсы	537	6.5	34	49	4.4
spragesiai	Попкорн	500	9	28	52	10
pieniskas-sokoladas	Молочный шоколад	534	7.7	30	57	2.5
juodasis-sokoladas	Тёмный шоколад 70 %	568	8	42	34	11
kakavos-milteliai	Какао-порошок без сахара	228	19.6	13.7	20.9	37
sausainiai	Сливочное печенье	482	6.5	20	68	2
ledai-plombyras	Пломбир	228	3.5	14	22	0
grietininis-tortas	Сметанный торт	332	4.5	17	40	0.6
obuoliu-pyragas	Яблочный пирог	240	2.4	11	32.4	1.6
baltyminis-batonelis	Протеиновый батончик	370	30	12	35	5
"""

private val englishSnapshot = """
kiausinis	Egg	143	12.6	9.5	0.7	0
virtas-kiausinis	Boiled egg	155	12.6	10.6	1.1	0
keptas-kiausinis	Fried egg	196	13.6	15.3	0.8	0
kiausinio-baltymas	Egg white	52	10.9	0.2	0.7	0
omletas	Omelette	154	10.6	11.7	0.6	0
plakta-kiausiniene	Scrambled eggs	149	10	11	1.6	0
pienas-2-5	Milk 2.5%	52	3.2	2.5	4.7	0
pienas-1	Milk 1%	42	3.4	1	5	0
kefyras	Kefir 2.5%	51	3	2.5	4	0
rugpienis	Soured milk	55	3	2.5	4.3	0
geriamasis-jogurtas	Drinking yogurt	75	2.8	2	11	0
naturalus-jogurtas	Plain yogurt 2.5%	60	3.8	2.5	4.7	0
graikiskas-jogurtas	Greek yogurt 2%	73	9.9	2	3.9	0
vaisinis-jogurtas	Fruit yogurt	95	3	2.2	15	0.2
varske-9	Curd cheese 9%	159	16.7	9	2	0
liesa-varske	Low-fat curd cheese 0.5%	77	16.5	0.5	1.8	0
grietine-20	Sour cream 20%	204	2.8	20	3.2	0
grietinele-10	Cream 10%	118	2.8	10	4	0
fermentinis-suris	Hard cheese (gouda type)	356	25	27.4	2.2	0
mocarela	Mozzarella	254	18	19	2.5	0
naminis-suris	Lithuanian farmer's cheese	200	18	13	2.5	0
glaistytas-surelis	Glazed curd snack	398	8	26	33	0
sviestas	Butter 82%	744	0.6	82	0.7	0
virti-ryziai	Boiled rice	130	2.7	0.3	27.8	0.4
virti-rudieji-ryziai	Boiled brown rice	123	2.7	1	24	1.6
virti-grikiai	Boiled buckwheat	92	3.4	0.6	17.2	2.7
virti-makaronai	Boiled pasta	158	5.8	0.9	29.1	1.8
virtas-bulguras	Cooked bulgur	83	3.1	0.2	14.1	4.5
virtas-kuskusas	Cooked couscous	112	3.8	0.2	21.8	1.4
virta-kinva	Cooked quinoa	120	4.4	1.9	18.5	2.8
avizine-kose-vandeny	Oatmeal made with water	71	2.5	1.5	10.3	1.7
avizine-kose-pienu	Oatmeal made with milk	102	4.2	3	14	1.3
manu-kose	Semolina porridge with milk	98	3	2.9	15	0.3
avizu-dribsniai	Rolled oats	371	13.2	6.5	58	10
musli	Muesli	355	10	6	60	7
granola	Granola	452	10	18	60	6
kukuruzu-dribsniai	Corn flakes	378	7	0.9	84	3
rugine-duona	Rye bread	236	6.5	1.5	46	6.5
batonas	White bread	265	8.9	3.2	49	2.7
pilno-grudo-duona	Wholegrain bread	247	13	3.4	39	7
skrebutis	Toast	293	9	4	52	2.9
lavasas	Wheat tortilla	312	8.2	8	49	3.5
ryziu-traputis	Rice cakes	380	8	2.8	77	4.2
kruasanas	Croissant	406	8.2	21	43	2.6
sviestine-bandele	Sweet bun	340	8	11	52	2
virtos-bulves	Boiled potatoes	87	1.9	0.1	18.2	1.8
bulviu-kose	Mashed potatoes	106	2	4	15.5	1.5
keptos-bulves	Roasted potatoes	149	2.5	5	23	2.2
bulvytes-fri	French fries	312	3.4	15	37	3.8
bulviniai-blynai	Potato pancakes	207	4	11	22	2
zemaiciu-blynai	Žemaičių potato pancakes with meat	222	7	11.5	22	2
cepelinai	Cepelinai (potato dumplings with meat)	179	6	7	22	1.8
kugelis	Kugelis (potato pudding)	189	5	9.5	20	1.8
vedarai	Vėdarai (potato sausage)	202	5	11.5	19	1.5
koldunai	Meat dumplings (boiled)	223	10	9	25	1.2
varskeciai	Curd pancakes (syrniki)	218	12	9	22	0.6
varskes-apkepas	Curd casserole	170	13	6	16	0.3
blynai	Thin pancakes (crêpes)	228	6	10	28	0.9
lietiniai-su-mesa	Meat-filled crêpes	199	9	9	20	1
kibinas	Kibinas (meat pastry)	294	10	15.5	28	1.3
balandeliai	Cabbage rolls	113	6	6	8	1.5
saltibarsciai	Cold beetroot soup	57	2.8	2.5	5.5	0.8
barsciai	Beetroot soup	50	1.5	2	6	1.2
kopustu-sriuba	Cabbage soup	37	1.4	1.2	4.5	1.2
vistienos-sriuba	Chicken noodle soup	45	3	1.4	5	0.4
zirniu-sriuba	Pea soup	80	4.5	1.8	10	3
grybu-sriuba	Mushroom soup	46	1.6	2	5	0.8
silke-pataluose	Herring under a fur coat	190	5	15	8	1.5
bulviu-misraine	Potato salad with mayonnaise	162	4	11.5	10	1.5
saltiena	Meat aspic	118	15	6	1	0
kepta-duona-cesnaku	Fried rye bread with garlic	388	7	21	40	5.5
skilandis	Skilandis (smoked meat sausage)	500	25	44	1	0
lasiniai	Salted pork fat	775	2.4	85	0	0
sakotis	Šakotis (tree cake)	428	7	22	50	0.8
tinginys	Tinginys (chocolate biscuit cake)	473	6	25	55	2
spurga	Doughnut	405	6	22	45	1.5
kuciukai	Kūčiukai (poppy-seed biscuits)	395	9	8.5	72	3
aguonu-pienas	Poppy-seed milk	70	1.5	3.6	7.5	1.5
spanguoliu-kisielius	Cranberry kisel	65	0.1	0	16	0.4
slyvu-kompotas	Dried-fruit compote	45	0.2	0.1	11	0.5
meduolis	Gingerbread cookie	410	4.5	9.5	77	2
kepta-vistienos-krutinele	Grilled chicken breast	160	31	3.6	0	0
vistienos-krutinele	Chicken breast (raw)	110	23	1.6	0	0
kepta-vistienos-slaunele	Roast chicken thigh (boneless)	207	26	11.5	0	0
kepta-kalakutiena	Roast turkey	150	29	3.5	0	0
kepta-antis	Roast duck	337	19	28	0	0
jautienos-kepsnys	Beef steak	216	27	12	0	0
kepta-malta-jautiena	Cooked ground beef	248	26	16	0	0
karbonadas	Fried pork chop	260	25	16	4	0.2
maltinis	Meat patty	250	15	17	9	0.6
desreles	Frankfurters	281	11	25	3	0
virta-desra	Cooked sausage (bologna)	263	12	23	2	0
rukyta-desra	Smoked sausage	452	22	40	1	0
virtas-kumpis	Cooked ham	118	19	4	1.5	0
kepta-sonine	Fried bacon	532	37	42	1.4	0
kepta-lasisa	Baked salmon	206	22	13	0	0
kepta-menke	Baked cod	100	23	0.9	0	0
sudyta-silke	Salted herring	215	19	15.5	0	0
tunas-savo-sultyse	Canned tuna in water	113	26	1	0	0
virtos-krevetes	Boiled shrimp	99	24	0.3	0.2	0
tofu	Tofu	151	15.8	8.7	1.2	2.3
spagetai-bolonese	Spaghetti bolognese	154	7.5	5.5	18	1.5
plovas	Chicken pilaf	172	8	6	21	1
trosinys	Meat and vegetable stew	112	7	5.5	8	1.5
grikiai-su-mesa	Buckwheat with meat	154	9	6	15	2
makaronai-su-suriu	Macaroni and cheese	194	8	8	22	1
pica	Ham and cheese pizza	253	11	9.5	30	2
kebabas	Kebab wrap	217	10	10.5	20	1.5
mesainis	Hamburger	258	13	11	26	1.5
desrainis	Hot dog	273	10	15	24	1
sumustinis-su-suriu	Cheese sandwich with butter	332	13.5	17.8	29	1.5
sumustinis-su-kumpiu	Ham sandwich with butter	252	11.5	10	29	1.5
pomidoras	Tomato	18	0.9	0.2	2.7	1.2
agurkas	Cucumber	15	0.7	0.1	3.1	0.5
morka	Carrot	41	0.9	0.2	6.8	2.8
paprika	Bell pepper	31	1	0.3	3.9	2.1
svogunas	Onion	40	1.1	0.1	7.6	1.7
virti-brokoliai	Boiled broccoli	35	2.4	0.4	3.9	3.3
kopustai	White cabbage	25	1.3	0.1	3.3	2.5
rauginti-kopustai	Sauerkraut	19	0.9	0.1	1.4	2.9
virti-burokeliai	Boiled beetroot	44	1.7	0.2	8	2
lapines-salotos	Lettuce	15	1.4	0.2	1.6	1.3
spinatai	Spinach	23	2.9	0.4	1.4	2.2
kepta-cukinija	Fried courgette	77	1.3	6	4	1.1
konservuoti-kukuruzai	Canned sweet corn	86	2.5	1.2	15	2.6
zalieji-zirneliai	Green peas	81	5.4	0.4	9.4	5.1
raudonosios-pupeles	Canned kidney beans	109	7	0.6	16	6
juodosios-pupeles	Canned black beans	132	8.9	0.5	15	8.7
virti-lesiai	Cooked lentils	116	9	0.4	12.2	7.9
virti-avinzirniai	Cooked chickpeas	164	8.9	2.6	19.8	7.6
humusas	Hummus	164	7.9	9.6	8.4	6
graikiskos-salotos	Greek salad	116	3.5	9.5	3.5	1.2
cezario-salotos	Caesar salad with chicken	173	11	11.5	6	1
darzoviu-salotos	Vegetable salad with oil	75	1	6	3.5	1.3
obuolys	Apple	52	0.3	0.2	11.4	2.4
bananas	Banana	89	1.1	0.3	20.2	2.6
kriause	Pear	57	0.4	0.1	12.1	3.1
apelsinas	Orange	47	0.9	0.1	9.4	2.4
mandarinas	Mandarin	53	0.8	0.3	11.5	1.8
kivis	Kiwi	61	1.1	0.5	11.7	3
persikas	Peach	39	0.9	0.3	8	1.5
slyva	Plum	46	0.7	0.3	10	1.4
avokadas	Avocado	160	2	14.7	1.8	6.7
vynuoges	Grapes	69	0.7	0.2	17.2	0.9
braskes	Strawberries	32	0.7	0.3	5.7	2
melynes	Blueberries	57	0.7	0.3	12.1	2.4
avietes	Raspberries	52	1.2	0.7	5.4	6.5
arbuzas	Watermelon	30	0.6	0.2	7.2	0.4
ananasas	Pineapple	50	0.5	0.1	11.7	1.4
mangas	Mango	60	0.8	0.4	13.4	1.6
datules	Dried dates	282	2.5	0.4	67	8
razinos	Raisins	299	3.1	0.5	75.5	3.7
graikiniai-riesutai	Walnuts	654	15.2	65.2	7	6.7
migdolai	Almonds	579	21.2	49.9	9.1	12.5
lazdyno-riesutai	Hazelnuts	628	15	60.8	7	9.7
zemes-riesutai	Roasted peanuts	585	24	49.7	13	8
anakardziai	Cashews	553	18.2	43.9	27	3.3
saulegrazos	Sunflower seeds	584	20.8	51.5	11.4	8.6
moliugu-seklos	Pumpkin seeds	559	30.2	49	4.7	6
linu-semenys	Flaxseed	534	18.3	42.2	1.6	27.3
zemes-riesutu-sviestas	Peanut butter	600	25	50	14	6
sokoladinis-kremas	Chocolate hazelnut spread	539	6.3	30.9	57.5	3.4
saulegrazu-aliejus	Sunflower oil	884	0	100	0	0
alyvuogiu-aliejus	Olive oil	884	0	100	0	0
majonezas	Mayonnaise 67%	615	1	67	2	0
kecupas	Ketchup	110	1.2	0.1	26	0.3
garstycios	Mustard	68	4.4	4	1.9	3.3
cukrus	Sugar	400	0	0	100	0
medus	Honey	304	0.3	0	82.2	0.2
uogiene	Jam	244	0.4	0.1	60	1
vanduo	Water	0	0	0	0	0
juoda-kava	Black coffee	1	0.1	0	0	0
kava-su-pienu	Coffee with milk	11	0.7	0.5	1	0
kava-su-pienu-cukrumi	Coffee with milk and sugar	19	0.7	0.5	3	0
kapucinas	Cappuccino	39	2	2	3.2	0
latte	Caffè latte	42	2.3	2	3.6	0
arbata	Tea without sugar	1	0	0	0.2	0
arbata-su-cukrumi	Tea with sugar	16	0	0	4	0
kakava	Hot chocolate with milk	79	3.5	2.4	10.5	0.8
apelsinu-sultys	Orange juice	45	0.7	0.2	10.4	0.2
obuoliu-sultys	Apple juice	46	0.1	0.1	11.2	0.2
kola	Cola	42	0	0	10.6	0
kola-be-cukraus	Sugar-free cola	0.3	0	0	0	0
gira	Kvass	27	0.2	0	6.5	0
aviziu-gerimas	Oat drink	46	1	1.5	6.7	0.8
baltyminis-kokteilis	Protein shake with water	37	7.3	0.5	1	0
bulviu-traskuciai	Potato crisps	537	6.5	34	49	4.4
spragesiai	Popcorn	500	9	28	52	10
pieniskas-sokoladas	Milk chocolate	534	7.7	30	57	2.5
juodasis-sokoladas	Dark chocolate 70%	568	8	42	34	11
kakavos-milteliai	Unsweetened cocoa powder	228	19.6	13.7	20.9	37
sausainiai	Butter biscuits	482	6.5	20	68	2
ledai-plombyras	Ice cream	228	3.5	14	22	0
grietininis-tortas	Sour cream cake	332	4.5	17	40	0.6
obuoliu-pyragas	Apple pie	240	2.4	11	32.4	1.6
baltyminis-batonelis	Protein bar	370	30	12	35	5
"""
