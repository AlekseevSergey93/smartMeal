-- Reference data with RU/EN translations and the initial dictionary of canonical ingredients.

-- ---------------------------------------------------------------------------
-- Meal categories
-- ---------------------------------------------------------------------------
INSERT INTO meal_category (code) VALUES ('BREAKFAST'), ('SOUP'), ('MAIN'), ('SALAD'), ('SNACK'), ('DESSERT');

INSERT INTO meal_category_i18n (meal_category_code, locale, name) VALUES
    ('BREAKFAST', 'en', 'Breakfast'),   ('BREAKFAST', 'ru', 'Завтрак'),
    ('SOUP',      'en', 'Soup'),        ('SOUP',      'ru', 'Суп'),
    ('MAIN',      'en', 'Main course'), ('MAIN',      'ru', 'Основное блюдо'),
    ('SALAD',     'en', 'Salad'),       ('SALAD',     'ru', 'Салат'),
    ('SNACK',     'en', 'Snack'),       ('SNACK',     'ru', 'Перекус'),
    ('DESSERT',   'en', 'Dessert'),     ('DESSERT',   'ru', 'Десерт');

-- ---------------------------------------------------------------------------
-- Cuisines
-- ---------------------------------------------------------------------------
INSERT INTO cuisine (code) VALUES
    ('RUSSIAN'), ('GREEK'), ('ITALIAN'), ('FRENCH'), ('JAPANESE'), ('ASIAN'),
    ('MEXICAN'), ('AMERICAN'), ('MEDITERRANEAN'), ('OTHER');

INSERT INTO cuisine_i18n (cuisine_code, locale, name) VALUES
    ('RUSSIAN',       'en', 'Russian'),         ('RUSSIAN',       'ru', 'Русская'),
    ('GREEK',         'en', 'Greek / Cypriot'), ('GREEK',         'ru', 'Греческая / кипрская'),
    ('ITALIAN',       'en', 'Italian'),         ('ITALIAN',       'ru', 'Итальянская'),
    ('FRENCH',        'en', 'French'),          ('FRENCH',        'ru', 'Французская'),
    ('JAPANESE',      'en', 'Japanese'),        ('JAPANESE',      'ru', 'Японская'),
    ('ASIAN',         'en', 'Asian'),           ('ASIAN',         'ru', 'Азиатская'),
    ('MEXICAN',       'en', 'Mexican'),         ('MEXICAN',       'ru', 'Мексиканская'),
    ('AMERICAN',      'en', 'American'),        ('AMERICAN',      'ru', 'Американская'),
    ('MEDITERRANEAN', 'en', 'Mediterranean'),   ('MEDITERRANEAN', 'ru', 'Средиземноморская'),
    ('OTHER',         'en', 'Other'),           ('OTHER',         'ru', 'Другая');

-- ---------------------------------------------------------------------------
-- Tags
-- ---------------------------------------------------------------------------
INSERT INTO tag (code) VALUES
    ('VEGAN'), ('VEGETARIAN'), ('KETO'), ('GLUTEN_FREE'), ('HIGH_PROTEIN'), ('LOW_CARB'), ('QUICK'), ('HEALTHY');

INSERT INTO tag_i18n (tag_code, locale, name) VALUES
    ('VEGAN',        'en', 'Vegan'),        ('VEGAN',        'ru', 'Веганское'),
    ('VEGETARIAN',   'en', 'Vegetarian'),   ('VEGETARIAN',   'ru', 'Вегетарианское'),
    ('KETO',         'en', 'Keto'),         ('KETO',         'ru', 'Кето'),
    ('GLUTEN_FREE',  'en', 'Gluten-free'),  ('GLUTEN_FREE',  'ru', 'Без глютена'),
    ('HIGH_PROTEIN', 'en', 'High protein'), ('HIGH_PROTEIN', 'ru', 'Высокобелковое'),
    ('LOW_CARB',     'en', 'Low carb'),     ('LOW_CARB',     'ru', 'Низкоуглеводное'),
    ('QUICK',        'en', 'Quick'),        ('QUICK',        'ru', 'Быстро'),
    ('HEALTHY',      'en', 'Healthy'),      ('HEALTHY',      'ru', 'Полезное');

-- ---------------------------------------------------------------------------
-- Equipment
-- ---------------------------------------------------------------------------
INSERT INTO equipment (code) VALUES
    ('KNIFE'), ('OVEN'), ('PAN'), ('POT'), ('MULTICOOKER'), ('GRILL'), ('BLENDER');

INSERT INTO equipment_i18n (equipment_code, locale, name) VALUES
    ('KNIFE',       'en', 'Knife'),       ('KNIFE',       'ru', 'Нож'),
    ('OVEN',        'en', 'Oven'),        ('OVEN',        'ru', 'Духовка'),
    ('PAN',         'en', 'Frying pan'),  ('PAN',         'ru', 'Сковорода'),
    ('POT',         'en', 'Pot'),         ('POT',         'ru', 'Кастрюля'),
    ('MULTICOOKER', 'en', 'Multicooker'), ('MULTICOOKER', 'ru', 'Мультиварка'),
    ('GRILL',       'en', 'Grill'),       ('GRILL',       'ru', 'Гриль'),
    ('BLENDER',     'en', 'Blender'),     ('BLENDER',     'ru', 'Блендер');

-- ---------------------------------------------------------------------------
-- Canonical ingredients.
-- Columns: code, category, base_unit, grams_per_piece, density, staple, animal origin (-> diet),
--          allergens ('|'-separated), EN name, RU name, RU aliases, EN aliases, FDC search query.
-- Nutrients are filled later from USDA FoodData Central by the import pipeline.
-- ---------------------------------------------------------------------------
CREATE TEMPORARY TABLE seed_ingredient (
    code       VARCHAR(64),
    category   VARCHAR(16),
    base_unit  VARCHAR(8),
    gpp        NUMERIC(8, 2),
    density    NUMERIC(6, 3),
    staple     BOOLEAN,
    animal     BOOLEAN,
    allergens  TEXT,
    name_en    TEXT,
    name_ru    TEXT,
    aliases_ru TEXT,
    aliases_en TEXT,
    fdc_query  TEXT
) ON COMMIT DROP;

INSERT INTO seed_ingredient VALUES
-- Meat
('chicken_breast', 'MEAT', 'G', 200, NULL, FALSE, TRUE, '', 'Chicken breast', 'Куриное филе',
 'куриное филе|куриная грудка|филе куриной грудки|филе курицы|куриные грудки|куриный фарш', 'chicken breast|chicken breasts|boneless skinless chicken breast|boneless skinless chicken breasts|ground chicken', 'chicken breast boneless skinless raw'),
('chicken_thigh', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Chicken thigh', 'Куриные бедра',
 'куриное бедро|куриные бедра|бедра куриные|филе куриных бедер|куриные бедрышки', 'chicken thigh|chicken thighs|boneless skinless chicken thighs', 'chicken thigh meat only raw'),
('chicken', 'MEAT', 'G', 1500, NULL, FALSE, TRUE, '', 'Chicken', 'Курица',
 'курица|цыпленок|куриные окорочка|куриные голени|куриные крылья|куриные крылышки', 'chicken|whole chicken|chicken wings|chicken drumsticks', 'chicken broilers or fryers meat and skin raw'),
('minced_beef', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Ground beef', 'Говяжий фарш',
 'говяжий фарш|фарш говяжий|мясной фарш|фарш мясной|фарш', 'ground beef|lean ground beef|minced beef', 'beef ground 85% lean meat raw'),
('beef', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Beef', 'Говядина',
 'говядина|говяжья вырезка|говяжья грудинка|говяжий стейк|телятина', 'beef|beef chuck|beef sirloin|stew meat|beef stew meat|steak|flank steak', 'beef chuck raw'),
('pork', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Pork', 'Свинина',
 'свинина|свиная шея|свиная вырезка|свиная корейка|свиные ребрышки|свиная грудинка|свиная лопатка', 'pork|pork loin|pork chops|pork shoulder|pork tenderloin', 'pork loin raw'),
('minced_pork', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Ground pork', 'Свиной фарш',
 'свиной фарш|фарш свиной', 'ground pork', 'pork ground raw'),
('lamb', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Lamb', 'Баранина',
 'баранина|ягненок|бараньи ребрышки|баранья нога|баранья лопатка|баранья корейка', 'lamb|leg of lamb|lamb chops|ground lamb', 'lamb leg raw'),
('turkey', 'MEAT', 'G', NULL, NULL, FALSE, TRUE, '', 'Turkey', 'Индейка',
 'индейка|филе индейки|фарш индейки|грудка индейки', 'turkey|turkey breast|ground turkey', 'turkey breast meat only raw'),
('bacon', 'MEAT', 'G', 15, NULL, FALSE, TRUE, '', 'Bacon', 'Бекон',
 'бекон|грудинка копченая|копченая грудинка|сыровяленая свиная грудинка|панчетта', 'bacon|bacon slices|slices bacon|pancetta', 'pork bacon raw'),
('ham', 'MEAT', 'G', 20, NULL, FALSE, TRUE, '', 'Ham', 'Ветчина',
 'ветчина|прошутто|хамон', 'ham|cooked ham|prosciutto', 'ham sliced regular'),
('sausage', 'MEAT', 'G', 50, NULL, FALSE, TRUE, '', 'Sausage', 'Колбаса',
 'колбаса|колбаски|сосиски|салями|чоризо|сардельки', 'sausage|sausages|italian sausage|pepperoni|chorizo|hot dogs', 'pork sausage fresh raw'),
-- Fish and seafood
('salmon', 'FISH', 'G', NULL, NULL, FALSE, TRUE, 'FISH', 'Salmon', 'Лосось',
 'лосось|семга|филе лосося|филе семги|форель|филе форели', 'salmon|salmon fillet|salmon fillets|trout', 'fish salmon atlantic farmed raw'),
('white_fish', 'FISH', 'G', NULL, NULL, FALSE, TRUE, 'FISH', 'White fish', 'Белая рыба',
 'белая рыба|филе белой рыбы|треска|филе трески|минтай|хек|судак|дорадо|сибас|тилапия', 'white fish|cod|cod fillets|tilapia|tilapia fillets|halibut|sea bass', 'fish cod atlantic raw'),
('tuna_canned', 'FISH', 'G', NULL, NULL, FALSE, TRUE, 'FISH', 'Canned tuna', 'Консервированный тунец',
 'консервированный тунец|тунец консервированный|тунец в собственном соку|тунец', 'canned tuna|tuna|tuna in water|solid white tuna', 'fish tuna light canned in water drained'),
('shrimp', 'FISH', 'G', NULL, NULL, FALSE, TRUE, 'SHELLFISH', 'Shrimp', 'Креветки',
 'креветки|тигровые креветки|королевские креветки|морепродукты|мидии|кальмары', 'shrimp|prawns|large shrimp|seafood|mussels|squid', 'crustaceans shrimp raw'),
-- Dairy
('milk', 'DAIRY', 'ML', NULL, 1.030, FALSE, TRUE, 'LACTOSE', 'Milk', 'Молоко',
 'молоко|коровье молоко', 'milk|whole milk|2% milk|skim milk', 'milk whole 3.25% milkfat'),
('cream', 'DAIRY', 'ML', NULL, 1.000, FALSE, TRUE, 'LACTOSE', 'Cream', 'Сливки',
 'сливки|жирные сливки|сливки 20%|сливки 33%|сливки 10%', 'cream|heavy cream|heavy whipping cream|whipping cream|half-and-half', 'cream fluid heavy whipping'),
('sour_cream', 'DAIRY', 'G', NULL, 1.000, FALSE, TRUE, 'LACTOSE', 'Sour cream', 'Сметана',
 'сметана', 'sour cream', 'cream sour cultured'),
('butter', 'DAIRY', 'G', NULL, 0.911, FALSE, TRUE, 'LACTOSE', 'Butter', 'Сливочное масло',
 'сливочное масло|масло сливочное|топленое масло|гхи', 'butter|unsalted butter|salted butter|melted butter|ghee', 'butter salted'),
('cheese_hard', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Hard cheese', 'Твердый сыр',
 'твердый сыр|сыр твердый|сыр|пармезан|сыр пармезан|чеддер|гауда|российский сыр|грана падано|пекорино', 'cheese|cheddar cheese|shredded cheddar cheese|parmesan cheese|grated parmesan cheese|parmesan|swiss cheese|pecorino', 'cheese cheddar'),
('mozzarella', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Mozzarella', 'Моцарелла',
 'моцарелла|сыр моцарелла|буррата', 'mozzarella|mozzarella cheese|shredded mozzarella cheese', 'cheese mozzarella whole milk'),
('feta', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Feta', 'Фета',
 'фета|сыр фета|брынза|сербская брынза|сыр брынза', 'feta|feta cheese|crumbled feta cheese', 'cheese feta'),
('halloumi', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Halloumi', 'Халлуми',
 'халлуми|халуми|сыр халлуми', 'halloumi|halloumi cheese', 'cheese halloumi'),
('cream_cheese', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Cream cheese', 'Сливочный сыр',
 'сливочный сыр|творожный сыр|крем-чиз|сыр филадельфия|маскарпоне|рикотта|сыр рикотта', 'cream cheese|mascarpone|ricotta|ricotta cheese', 'cheese cream'),
('cottage_cheese', 'DAIRY', 'G', NULL, NULL, FALSE, TRUE, 'LACTOSE', 'Cottage cheese', 'Творог',
 'творог|зерненый творог|творог 5%|творог 9%', 'cottage cheese', 'cheese cottage lowfat 2% milkfat'),
('yogurt', 'DAIRY', 'G', NULL, 1.030, FALSE, TRUE, 'LACTOSE', 'Yogurt', 'Йогурт',
 'йогурт|греческий йогурт|натуральный йогурт|кефир|ряженка', 'yogurt|greek yogurt|plain yogurt|plain greek yogurt|buttermilk', 'yogurt greek plain whole milk'),
-- Eggs
('egg', 'OTHER', 'PCS', 50, NULL, FALSE, TRUE, 'EGGS', 'Egg', 'Яйцо',
 'яйцо|яйца|куриное яйцо|куриные яйца|яйца куриные|перепелиные яйца', 'egg|eggs|large egg|large eggs', 'egg whole raw fresh'),
('egg_yolk', 'OTHER', 'PCS', 17, NULL, FALSE, TRUE, 'EGGS', 'Egg yolk', 'Яичный желток',
 'яичный желток|желток|желтки|яичные желтки', 'egg yolk|egg yolks', 'egg yolk raw fresh'),
('egg_white', 'OTHER', 'PCS', 33, NULL, FALSE, TRUE, 'EGGS', 'Egg white', 'Яичный белок',
 'яичный белок|яичные белки|белки', 'egg white|egg whites', 'egg white raw fresh'),
-- Vegetables
('onion', 'VEGETABLE', 'G', 110, NULL, FALSE, FALSE, '', 'Onion', 'Репчатый лук',
 'лук|репчатый лук|лук репчатый|луковица|белый лук|шалот|лук-шалот', 'onion|onions|yellow onion|white onion|chopped onion|shallot|shallots', 'onions raw'),
('red_onion', 'VEGETABLE', 'G', 110, NULL, FALSE, FALSE, '', 'Red onion', 'Красный лук',
 'красный лук|лук красный|ялтинский лук|фиолетовый лук', 'red onion|red onions', 'onions red raw'),
('green_onion', 'VEGETABLE', 'G', 15, NULL, FALSE, FALSE, '', 'Green onion', 'Зеленый лук',
 'зеленый лук|лук зеленый|перья зеленого лука|лук-порей|порей', 'green onion|green onions|scallions|leek|leeks', 'onions spring or scallions raw'),
('garlic', 'VEGETABLE', 'G', 5, NULL, FALSE, FALSE, '', 'Garlic', 'Чеснок',
 'чеснок|зубчик чеснока|чеснок зубчики|зубчики чеснока', 'garlic|garlic cloves|cloves garlic|clove garlic|minced garlic', 'garlic raw'),
('carrot', 'VEGETABLE', 'G', 70, NULL, FALSE, FALSE, '', 'Carrot', 'Морковь',
 'морковь|морковка', 'carrot|carrots', 'carrots raw'),
('potato', 'VEGETABLE', 'G', 150, NULL, FALSE, FALSE, '', 'Potato', 'Картофель',
 'картофель|картошка|молодой картофель', 'potato|potatoes|russet potatoes|red potatoes|yukon gold potatoes', 'potatoes flesh and skin raw'),
('sweet_potato', 'VEGETABLE', 'G', 200, NULL, FALSE, FALSE, '', 'Sweet potato', 'Батат',
 'батат|сладкий картофель', 'sweet potato|sweet potatoes', 'sweet potato raw unprepared'),
('tomato', 'VEGETABLE', 'G', 120, NULL, FALSE, FALSE, '', 'Tomato', 'Помидор',
 'помидор|помидоры|томат|томаты|помидоры черри|черри', 'tomato|tomatoes|cherry tomatoes|roma tomatoes|grape tomatoes', 'tomatoes red ripe raw'),
('tomato_canned', 'VEGETABLE', 'G', NULL, 1.050, FALSE, FALSE, '', 'Canned tomatoes', 'Томаты в собственном соку',
 'томаты в собственном соку|помидоры в собственном соку|консервированные томаты|томаты консервированные|протертые томаты|томатный соус|пассата|томатное пюре', 'canned tomatoes|diced tomatoes|crushed tomatoes|tomato sauce|whole peeled tomatoes|canned diced tomatoes', 'tomatoes red ripe canned packed in tomato juice'),
('tomato_paste', 'VEGETABLE', 'G', NULL, 1.100, FALSE, FALSE, '', 'Tomato paste', 'Томатная паста',
 'томатная паста', 'tomato paste', 'tomato products canned paste'),
('cucumber', 'VEGETABLE', 'G', 120, NULL, FALSE, FALSE, '', 'Cucumber', 'Огурец',
 'огурец|огурцы|свежий огурец|свежие огурцы', 'cucumber|cucumbers|english cucumber', 'cucumber with peel raw'),
('bell_pepper', 'VEGETABLE', 'G', 150, NULL, FALSE, FALSE, '', 'Bell pepper', 'Сладкий перец',
 'болгарский перец|перец болгарский|сладкий перец|перец сладкий|красный сладкий перец|сладкий красный перец', 'bell pepper|red bell pepper|green bell pepper|yellow bell pepper', 'peppers sweet red raw'),
('chili_pepper', 'VEGETABLE', 'G', 15, NULL, FALSE, FALSE, '', 'Chili pepper', 'Перец чили',
 'перец чили|чили|острый перец|красный острый перец|халапеньо', 'chili pepper|jalapeno|jalapeno pepper|jalapeno peppers|red chile pepper|serrano pepper', 'peppers jalapeno raw'),
('zucchini', 'VEGETABLE', 'G', 200, NULL, FALSE, FALSE, '', 'Zucchini', 'Кабачок',
 'кабачок|кабачки|цукини', 'zucchini|zucchinis', 'squash summer zucchini includes skin raw'),
('eggplant', 'VEGETABLE', 'G', 300, NULL, FALSE, FALSE, '', 'Eggplant', 'Баклажан',
 'баклажан|баклажаны', 'eggplant|eggplants', 'eggplant raw'),
('cabbage', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Cabbage', 'Капуста',
 'капуста|белокочанная капуста|капуста белокочанная|пекинская капуста|краснокочанная капуста|квашеная капуста', 'cabbage|green cabbage|red cabbage|napa cabbage|sauerkraut', 'cabbage raw'),
('broccoli', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Broccoli', 'Брокколи',
 'брокколи', 'broccoli|broccoli florets', 'broccoli raw'),
('cauliflower', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Cauliflower', 'Цветная капуста',
 'цветная капуста', 'cauliflower|cauliflower florets', 'cauliflower raw'),
('spinach', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Spinach', 'Шпинат',
 'шпинат|листья шпината|молодой шпинат', 'spinach|baby spinach|fresh spinach', 'spinach raw'),
('lettuce', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Lettuce', 'Салатные листья',
 'салатные листья|листья салата|салат айсберг|салат романо|руккола|микс салатов|салат', 'lettuce|romaine lettuce|iceberg lettuce|arugula|mixed salad greens|salad greens', 'lettuce green leaf raw'),
('mushrooms', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Mushrooms', 'Грибы',
 'грибы|шампиньоны|вешенки|белые грибы|лесные грибы', 'mushrooms|sliced mushrooms|white mushrooms|fresh mushrooms|cremini mushrooms', 'mushrooms white raw'),
('celery', 'VEGETABLE', 'G', 40, NULL, FALSE, FALSE, 'CELERY', 'Celery', 'Сельдерей',
 'сельдерей|стебель сельдерея|стебли сельдерея|черешковый сельдерей|корень сельдерея', 'celery|celery stalk|celery stalks|stalks celery', 'celery raw'),
('beetroot', 'VEGETABLE', 'G', 150, NULL, FALSE, FALSE, '', 'Beetroot', 'Свекла',
 'свекла|свёкла|свеклы', 'beet|beets|beetroot', 'beets raw'),
('pumpkin', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Pumpkin', 'Тыква',
 'тыква|мякоть тыквы', 'pumpkin|butternut squash|pumpkin puree', 'pumpkin raw'),
('corn', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Sweet corn', 'Кукуруза',
 'кукуруза|консервированная кукуруза|сладкая кукуруза', 'corn|sweet corn|corn kernels|frozen corn|whole kernel corn', 'corn sweet yellow raw'),
('green_peas', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Green peas', 'Зеленый горошек',
 'зеленый горошек|горошек|консервированный горошек|замороженный горошек', 'peas|green peas|frozen peas', 'peas green raw'),
('green_beans', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Green beans', 'Стручковая фасоль',
 'стручковая фасоль|зеленая фасоль', 'green beans|fresh green beans', 'beans snap green raw'),
('olives', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Olives', 'Оливки',
 'оливки|маслины|оливки каламата', 'olives|black olives|kalamata olives|green olives', 'olives ripe canned'),
('ginger', 'VEGETABLE', 'G', 20, NULL, FALSE, FALSE, '', 'Ginger', 'Имбирь',
 'имбирь|свежий имбирь|корень имбиря', 'ginger|fresh ginger|ginger root|grated fresh ginger|minced fresh ginger', 'ginger root raw'),
-- Fresh herbs
('parsley', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Parsley', 'Петрушка',
 'петрушка|зелень петрушки|свежая петрушка', 'parsley|fresh parsley|chopped fresh parsley|flat-leaf parsley', 'parsley fresh'),
('dill', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Dill', 'Укроп',
 'укроп|зелень укропа|свежий укроп', 'dill|fresh dill', 'dill weed fresh'),
('cilantro', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Cilantro', 'Кинза',
 'кинза|зелень кинзы|свежая кинза', 'cilantro|fresh cilantro|chopped fresh cilantro', 'coriander cilantro leaves raw'),
('basil', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Basil', 'Базилик',
 'базилик|свежий базилик|листья базилика', 'basil|fresh basil|fresh basil leaves', 'basil fresh'),
('mint', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Mint', 'Мята',
 'мята|свежая мята|листья мяты', 'mint|fresh mint|mint leaves', 'spearmint fresh'),
-- Fruit
('avocado', 'FRUIT', 'G', 150, NULL, FALSE, FALSE, '', 'Avocado', 'Авокадо',
 'авокадо', 'avocado|avocados', 'avocados raw all commercial varieties'),
('lemon', 'FRUIT', 'G', 100, NULL, FALSE, FALSE, '', 'Lemon', 'Лимон',
 'лимон|лимоны|цедра лимона|лимонная цедра', 'lemon|lemons|lemon zest', 'lemons raw without peel'),
('lemon_juice', 'FRUIT', 'ML', NULL, 1.030, FALSE, FALSE, '', 'Lemon juice', 'Лимонный сок',
 'лимонный сок|сок лимона|сок половины лимона', 'lemon juice|fresh lemon juice', 'lemon juice raw'),
('lime', 'FRUIT', 'G', 60, NULL, FALSE, FALSE, '', 'Lime', 'Лайм',
 'лайм|сок лайма|цедра лайма', 'lime|limes|lime juice|lime zest', 'limes raw'),
('apple', 'FRUIT', 'G', 180, NULL, FALSE, FALSE, '', 'Apple', 'Яблоко',
 'яблоко|яблоки|зеленое яблоко', 'apple|apples|granny smith apples', 'apples raw with skin'),
('banana', 'FRUIT', 'G', 120, NULL, FALSE, FALSE, '', 'Banana', 'Банан',
 'банан|бананы', 'banana|bananas', 'bananas raw'),
('orange', 'FRUIT', 'G', 150, NULL, FALSE, FALSE, '', 'Orange', 'Апельсин',
 'апельсин|апельсины|апельсиновый сок|цедра апельсина', 'orange|oranges|orange juice|orange zest', 'oranges raw all commercial varieties'),
('berries', 'FRUIT', 'G', NULL, NULL, FALSE, FALSE, '', 'Berries', 'Ягоды',
 'ягоды|клубника|малина|черника|голубика|смородина|вишня|замороженные ягоды', 'berries|strawberries|blueberries|raspberries|cherries|frozen berries', 'strawberries raw'),
('dried_fruit', 'FRUIT', 'G', NULL, NULL, FALSE, FALSE, '', 'Dried fruit', 'Сухофрукты',
 'сухофрукты|изюм|курага|чернослив|финики', 'dried fruit|raisins|dried cranberries|dates|prunes', 'raisins seedless'),
-- Grains, flour, bakery
('flour', 'GRAIN', 'G', NULL, 0.530, FALSE, FALSE, 'GLUTEN', 'Wheat flour', 'Пшеничная мука',
 'мука|пшеничная мука|мука пшеничная|мука высшего сорта|цельнозерновая мука', 'flour|all-purpose flour|whole wheat flour|bread flour|self-rising flour', 'wheat flour white all-purpose enriched bleached'),
('rice', 'GRAIN', 'G', NULL, 0.850, FALSE, FALSE, '', 'Rice', 'Рис',
 'рис|рис длиннозерный|рис басмати|рис для ризотто|рис арборио|рис жасмин|круглый рис', 'rice|white rice|long-grain white rice|basmati rice|arborio rice|jasmine rice|brown rice', 'rice white long-grain regular raw enriched'),
('buckwheat', 'GRAIN', 'G', NULL, 0.800, FALSE, FALSE, '', 'Buckwheat', 'Гречка',
 'гречка|гречневая крупа|гречневая крупа ядрица', 'buckwheat|buckwheat groats', 'buckwheat groats roasted dry'),
('oats', 'GRAIN', 'G', NULL, 0.400, FALSE, FALSE, 'GLUTEN', 'Oats', 'Овсяные хлопья',
 'овсяные хлопья|овсянка|геркулес|овсяная крупа|гранола', 'oats|rolled oats|old-fashioned oats|quick oats|quick-cooking oats|granola', 'oats whole grain rolled old fashioned'),
('pasta', 'GRAIN', 'G', NULL, NULL, FALSE, FALSE, 'GLUTEN', 'Pasta', 'Макароны',
 'макароны|паста|спагетти|пенне|фузилли|феттуччине|лингвини|тальятелле|лапша|лазанья|листы лазаньи', 'pasta|spaghetti|penne|penne pasta|linguine|fettuccine|egg noodles|noodles|macaroni|elbow macaroni|lasagna noodles', 'pasta dry enriched'),
('bread', 'GRAIN', 'G', 30, NULL, FALSE, FALSE, 'GLUTEN', 'Bread', 'Хлеб',
 'хлеб|батон|багет|белый хлеб|ржаной хлеб|чиабатта|хлеб для тостов|тостовый хлеб|лаваш|пита|тортилья|круассан|булочка|булочки', 'bread|white bread|french bread|baguette|pita bread|tortillas|flour tortillas|croissant|hamburger buns|buns', 'bread white wheat'),
('breadcrumbs', 'GRAIN', 'G', NULL, 0.450, FALSE, FALSE, 'GLUTEN', 'Breadcrumbs', 'Панировочные сухари',
 'панировочные сухари|сухари|панко', 'bread crumbs|breadcrumbs|panko|panko bread crumbs|dry bread crumbs', 'bread crumbs dry grated plain'),
('bulgur', 'GRAIN', 'G', NULL, 0.750, FALSE, FALSE, 'GLUTEN', 'Bulgur', 'Булгур',
 'булгур|кускус', 'bulgur|couscous', 'bulgur dry'),
('quinoa', 'GRAIN', 'G', NULL, 0.750, FALSE, FALSE, '', 'Quinoa', 'Киноа',
 'киноа', 'quinoa', 'quinoa uncooked'),
('semolina', 'GRAIN', 'G', NULL, 0.700, FALSE, FALSE, 'GLUTEN', 'Semolina', 'Манная крупа',
 'манная крупа|манка', 'semolina', 'semolina enriched'),
('starch', 'GRAIN', 'G', NULL, 0.600, TRUE, FALSE, '', 'Starch', 'Крахмал',
 'крахмал|кукурузный крахмал|картофельный крахмал', 'cornstarch|corn starch|potato starch', 'cornstarch'),
-- Legumes, soy
('chickpeas', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Chickpeas', 'Нут',
 'нут|консервированный нут', 'chickpeas|garbanzo beans', 'chickpeas garbanzo beans mature seeds canned drained'),
('lentils', 'VEGETABLE', 'G', NULL, 0.850, FALSE, FALSE, '', 'Lentils', 'Чечевица',
 'чечевица|красная чечевица|зеленая чечевица', 'lentils|red lentils|green lentils', 'lentils raw'),
('beans', 'VEGETABLE', 'G', NULL, NULL, FALSE, FALSE, '', 'Beans', 'Фасоль',
 'фасоль|красная фасоль|белая фасоль|консервированная фасоль', 'beans|black beans|kidney beans|white beans|cannellini beans|pinto beans', 'beans kidney red mature seeds canned drained'),
('tofu', 'OTHER', 'G', NULL, NULL, FALSE, FALSE, 'SOY', 'Tofu', 'Тофу',
 'тофу', 'tofu|firm tofu|extra-firm tofu', 'tofu raw firm'),
-- Nuts and seeds
('walnuts', 'OTHER', 'G', NULL, 0.450, FALSE, FALSE, 'NUTS', 'Walnuts', 'Грецкие орехи',
 'грецкие орехи|грецкий орех|орехи|пекан', 'walnuts|chopped walnuts|pecans|chopped pecans|nuts', 'nuts walnuts english'),
('almonds', 'OTHER', 'G', NULL, 0.550, FALSE, FALSE, 'NUTS', 'Almonds', 'Миндаль',
 'миндаль|миндальные лепестки|кешью|фундук|кедровые орехи|фисташки', 'almonds|sliced almonds|cashews|pine nuts|pistachios|hazelnuts', 'nuts almonds'),
('peanuts', 'OTHER', 'G', NULL, 0.600, FALSE, FALSE, 'PEANUTS', 'Peanuts', 'Арахис',
 'арахис|арахисовая паста', 'peanuts|peanut butter|creamy peanut butter', 'peanuts all types raw'),
('sesame', 'SPICE', 'G', NULL, 0.600, TRUE, FALSE, 'SESAME', 'Sesame seeds', 'Кунжут',
 'кунжут|семена кунжута|тахини|кунжутная паста', 'sesame seeds|tahini', 'seeds sesame seeds whole dried'),
-- Oils
('olive_oil', 'OIL', 'ML', NULL, 0.910, TRUE, FALSE, '', 'Olive oil', 'Оливковое масло',
 'оливковое масло|масло оливковое|оливковое масло extra virgin', 'olive oil|extra-virgin olive oil|extra virgin olive oil', 'oil olive salad or cooking'),
('vegetable_oil', 'OIL', 'ML', NULL, 0.920, TRUE, FALSE, '', 'Vegetable oil', 'Растительное масло',
 'растительное масло|масло растительное|подсолнечное масло|масло подсолнечное|рафинированное масло|кунжутное масло|масло для жарки|масло для фритюра', 'vegetable oil|canola oil|sesame oil|cooking spray|oil|coconut oil', 'oil soybean salad or cooking'),
-- Spices and baking staples
('salt', 'SPICE', 'G', NULL, 1.200, TRUE, FALSE, '', 'Salt', 'Соль',
 'соль|морская соль|крупная соль|поваренная соль', 'salt|kosher salt|sea salt|table salt', 'salt table'),
('black_pepper', 'SPICE', 'G', NULL, 0.500, TRUE, FALSE, '', 'Black pepper', 'Черный перец',
 'черный перец|молотый черный перец|перец черный молотый|черный молотый перец|перец|черный перец горошком|смесь перцев|душистый перец', 'black pepper|ground black pepper|freshly ground black pepper|pepper', 'spices pepper black'),
('paprika', 'SPICE', 'G', NULL, 0.450, TRUE, FALSE, '', 'Paprika', 'Паприка',
 'паприка|копченая паприка|сладкая паприка|молотая паприка', 'paprika|smoked paprika', 'spices paprika'),
('cumin', 'SPICE', 'G', NULL, 0.450, TRUE, FALSE, '', 'Cumin', 'Зира',
 'зира|кумин|молотый кумин', 'cumin|ground cumin', 'spices cumin seed'),
('cinnamon', 'SPICE', 'G', NULL, 0.500, TRUE, FALSE, '', 'Cinnamon', 'Корица',
 'корица|молотая корица', 'cinnamon|ground cinnamon', 'spices cinnamon ground'),
('dried_herbs', 'SPICE', 'G', NULL, 0.300, TRUE, FALSE, '', 'Dried herbs', 'Сушеные травы',
 'сушеные травы|орегано|тимьян|чабрец|розмарин|прованские травы|итальянские травы|сушеный базилик|майоран|лавровый лист', 'dried herbs|oregano|dried oregano|thyme|dried thyme|fresh thyme|rosemary|fresh rosemary|italian seasoning|bay leaf|bay leaves|dried basil', 'spices oregano dried'),
('ground_spices', 'SPICE', 'G', NULL, 0.450, TRUE, FALSE, '', 'Spices', 'Специи',
 'специи|приправа|чили-пудра|куркума|карри|молотый имбирь|мускатный орех|молотый кориандр|кориандр|хлопья чили|молотый чили|кайенский перец|гвоздика|хмели-сунели|кардамон|чесночный порошок', 'spices|seasoning|turmeric|curry powder|ground ginger|ground nutmeg|nutmeg|ground coriander|red pepper flakes|crushed red pepper flakes|cayenne pepper|chili powder|garlic powder|onion powder|ground cloves', 'spices curry powder'),
('vanilla', 'SPICE', 'G', NULL, 0.880, TRUE, FALSE, '', 'Vanilla', 'Ваниль',
 'ваниль|ванилин|ванильный сахар|ванильный экстракт|стручок ванили', 'vanilla|vanilla extract|vanilla bean', 'vanilla extract'),
('baking_powder', 'SPICE', 'G', NULL, 0.900, TRUE, FALSE, '', 'Baking powder', 'Разрыхлитель',
 'разрыхлитель|разрыхлитель теста|сода|пищевая сода|гашеная сода', 'baking powder|baking soda', 'leavening agents baking powder double-acting'),
('yeast', 'SPICE', 'G', NULL, 0.600, TRUE, FALSE, '', 'Yeast', 'Дрожжи',
 'дрожжи|сухие дрожжи|свежие дрожжи|быстродействующие дрожжи', 'yeast|active dry yeast|instant yeast', 'leavening agents yeast baker''s active dry'),
-- Other
('sugar', 'OTHER', 'G', NULL, 0.850, TRUE, FALSE, '', 'Sugar', 'Сахар',
 'сахар|сахарный песок|сахарная пудра|коричневый сахар|тростниковый сахар', 'sugar|white sugar|granulated sugar|brown sugar|packed brown sugar|confectioners'' sugar|powdered sugar', 'sugars granulated'),
('honey', 'OTHER', 'G', NULL, 1.420, FALSE, TRUE, '', 'Honey', 'Мед',
 'мед|мёд|жидкий мед', 'honey', 'honey'),
('chocolate', 'OTHER', 'G', NULL, 0.600, FALSE, FALSE, '', 'Chocolate', 'Шоколад',
 'шоколад|темный шоколад|горький шоколад|молочный шоколад|какао|какао-порошок|шоколадные капли', 'chocolate|dark chocolate|semisweet chocolate chips|chocolate chips|cocoa powder|unsweetened cocoa powder', 'chocolate dark 70-85% cacao solids'),
('soy_sauce', 'OTHER', 'ML', NULL, 1.150, TRUE, FALSE, 'SOY|GLUTEN', 'Soy sauce', 'Соевый соус',
 'соевый соус', 'soy sauce|low-sodium soy sauce', 'soy sauce made from soy and wheat shoyu'),
('vinegar', 'OTHER', 'ML', NULL, 1.010, TRUE, FALSE, '', 'Vinegar', 'Уксус',
 'уксус|винный уксус|бальзамический уксус|яблочный уксус|рисовый уксус|бальзамик', 'vinegar|balsamic vinegar|apple cider vinegar|red wine vinegar|white vinegar|rice vinegar', 'vinegar distilled'),
('mustard', 'OTHER', 'G', NULL, 1.050, TRUE, FALSE, 'MUSTARD', 'Mustard', 'Горчица',
 'горчица|дижонская горчица|зернистая горчица', 'mustard|dijon mustard|prepared mustard|yellow mustard', 'mustard prepared yellow'),
('mayonnaise', 'OTHER', 'G', NULL, 0.950, FALSE, TRUE, 'EGGS', 'Mayonnaise', 'Майонез',
 'майонез', 'mayonnaise', 'salad dressing mayonnaise regular'),
('ketchup', 'OTHER', 'G', NULL, 1.150, FALSE, FALSE, '', 'Ketchup', 'Кетчуп',
 'кетчуп', 'ketchup', 'catsup'),
('broth', 'OTHER', 'ML', NULL, 1.000, FALSE, TRUE, '', 'Broth', 'Бульон',
 'бульон|куриный бульон|говяжий бульон|мясной бульон', 'broth|stock|chicken broth|chicken stock|beef broth|beef stock', 'soup chicken broth ready-to-serve'),
('vegetable_broth', 'OTHER', 'ML', NULL, 1.000, FALSE, FALSE, '', 'Vegetable broth', 'Овощной бульон',
 'овощной бульон', 'vegetable broth|vegetable stock', 'soup vegetable broth ready to serve'),
('water', 'OTHER', 'ML', NULL, 1.000, TRUE, FALSE, '', 'Water', 'Вода',
 'вода|холодная вода|теплая вода|горячая вода|кипяток|ледяная вода|питьевая вода', 'water|warm water|cold water|hot water|boiling water|ice water', NULL),
('wine', 'OTHER', 'ML', NULL, 0.990, FALSE, FALSE, '', 'Wine', 'Вино',
 'вино|белое вино|красное вино|сухое белое вино|сухое красное вино', 'wine|white wine|red wine|dry white wine|dry red wine', 'alcoholic beverage wine table red'),
('coconut_milk', 'OTHER', 'ML', NULL, 1.000, FALSE, FALSE, '', 'Coconut milk', 'Кокосовое молоко',
 'кокосовое молоко|кокосовые сливки', 'coconut milk|coconut cream', 'nuts coconut milk canned'),
('gelatin', 'OTHER', 'G', NULL, 0.700, FALSE, TRUE, '', 'Gelatin', 'Желатин',
 'желатин|листовой желатин', 'gelatin|unflavored gelatin', 'gelatin desserts dry mix');

INSERT INTO ingredient (id, code, category, base_unit, grams_per_piece, density_g_per_ml,
                        fdc_query, is_staple, diet, created_at, updated_at)
SELECT gen_random_uuid(), code, category, base_unit, gpp, density, fdc_query, staple,
       CASE
           WHEN category IN ('MEAT', 'FISH') OR code IN ('broth', 'gelatin') THEN 'NON_VEGETARIAN'
           WHEN animal THEN 'VEGETARIAN'
           ELSE 'VEGAN'
       END,
       now(), now()
FROM seed_ingredient;

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, 'en', s.name_en FROM seed_ingredient s JOIN ingredient i ON i.code = s.code
UNION ALL
SELECT i.id, 'ru', s.name_ru FROM seed_ingredient s JOIN ingredient i ON i.code = s.code;

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT DISTINCT i.id, 'ru', trim(a)
FROM seed_ingredient s JOIN ingredient i ON i.code = s.code, unnest(string_to_array(s.aliases_ru, '|')) AS a
WHERE trim(a) <> ''
UNION
SELECT DISTINCT i.id, 'en', trim(a)
FROM seed_ingredient s JOIN ingredient i ON i.code = s.code, unnest(string_to_array(s.aliases_en, '|')) AS a
WHERE trim(a) <> '';

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT DISTINCT i.id, trim(a)
FROM seed_ingredient s JOIN ingredient i ON i.code = s.code, unnest(string_to_array(s.allergens, '|')) AS a
WHERE trim(a) <> '';

-- Water has no nutrients; set manually so FDC lookup is skipped.
UPDATE ingredient
SET kcal_100 = 0, protein_100 = 0, fat_100 = 0, carbs_100 = 0, fiber_100 = 0, sugar_100 = 0, salt_100 = 0,
    nutrient_source = 'MANUAL'
WHERE code = 'water';
