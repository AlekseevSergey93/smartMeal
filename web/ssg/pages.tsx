import type { ReactNode } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import type { RecipeDetails, Locale } from '../src/api/types';
import { IngredientList, amount } from '../src/components/IngredientList';
import { MacroLine } from '../src/components/ui';
import { PhotoCredit } from '../src/components/PhotoCredit';
import i18n from '../src/i18n';

export type Card = Pick<RecipeDetails, 'id' | 'title' | 'imageUrl' | 'photoCredit' | 'category' | 'cuisine'> & {
  lang: Locale;
  path: string;
};
type Page = {
  path: string;
  title: string;
  description: string;
  alternates?: string[];
  recipe?: RecipeDetails;
  children: ReactNode;
};

export function schema(r: RecipeDetails, origin: string, description: string) {
  const n = r.nutrition;
  return {
    '@context': 'https://schema.org', '@type': 'Recipe',
    name: r.title, image: [origin + r.imageUrl], description,
    recipeCategory: r.category?.name, recipeCuisine: r.cuisine?.name,
    recipeYield: '1',
    totalTime: r.cookTimeMin ? 'PT' + r.cookTimeMin + 'M' : undefined,
    recipeIngredient: r.ingredients.map(i => [i.name, amount(i, i18n.t)].join(' ').trim()),
    recipeInstructions: r.steps.map(step => ({ '@type': 'HowToStep', text: step.text })),
    nutrition: n ? {
      '@type': 'NutritionInformation', calories: Math.round(n.kcal) + ' kcal',
      proteinContent: Math.round(n.protein) + ' g', fatContent: Math.round(n.fat) + ' g',
      carbohydrateContent: Math.round(n.carbs) + ' g',
    } : undefined,
  };
}

export function renderPage(page: Page, origin: string, script: string, css: string[]) {
  const { path, title, description, alternates = [], recipe: r, children } = page;
  const lang = i18n.language;
  const ru = lang === 'ru';
  const url = origin + path;
  const heading = title + ' | SmartMeal';
  const t = i18n.t;
  return '<!doctype html>' + renderToStaticMarkup(<html lang={lang}>
    <head>
      <meta charSet="utf-8" />
      <meta name="viewport" content="width=device-width, initial-scale=1" />
      <title>{heading}</title>
      <meta name="description" content={description} />
      <link rel="canonical" href={url} />
      {alternates.map(href => <link key={href} rel="alternate" hrefLang={href.split('/')[1]} href={origin + href} />)}
      <meta property="og:type" content={r ? 'article' : 'website'} />
      <meta property="og:url" content={url} />
      <meta property="og:title" content={heading} />
      <meta property="og:description" content={description} />
      {r && <meta property="og:image" content={origin + r.imageUrl} />}
      {r && <script type="application/ld+json" dangerouslySetInnerHTML={{
        __html: JSON.stringify(schema(r, origin, description)).replaceAll('<', '\\u003c'),
      }} />}
      {css.map(file => <link key={file} rel="stylesheet" href={'/' + file} />)}
      <script type="module" src={'/' + script} />
    </head>
    <body>
      <header className="topbar">
        <a className="brand" href={'/' + lang + '/recipes'}>SmartMeal</a>
        <nav>
          <a href={'/' + lang + '/recipes'}>{t('nav.catalog')}</a>
          <a href="/recipes" data-search="">{t('common.search')}</a>
          <a href="/plans" data-plan="">{t('nav.plans')}</a>
          <a href="/register">{t('nav.register')}</a>
        </nav>
        <div className="topbar-end">{alternates.map(href =>
          <a key={href} aria-current={href === path ? 'page' : undefined} href={href}>{href.split('/')[1].toUpperCase()}</a>)}</div>
      </header>
      <main className="stack publication">{children}</main>
      <footer className="topbar">
        <a href={'/' + lang + '/about'}>{ru ? 'О проекте и контакты' : 'About & contact'}</a>
        <a href={'/' + lang + '/privacy'}>{ru ? 'Конфиденциальность' : 'Privacy'}</a>
        <button type="button" className="link" hidden id="consent">{ru ? 'Настроить cookies' : 'Cookie settings'}</button>
      </footer>
    </body>
  </html>);
}

export function Cards({ items }: { items: Card[] }) {
  return <div className="cards">{items.map(item => <article key={item.id} className="recipe-card">
    <a className="thumb" href={item.path} tabIndex={-1} aria-hidden="true">
      <img src={item.imageUrl!} alt="" loading="lazy" />
    </a>
    <div className="body">
      <a className="title" href={item.path}>{item.title}</a>
      <PhotoCredit recipe={item} />
    </div>
  </article>)}</div>;
}

export function groups(r: Pick<Card, 'category' | 'cuisine'>, lang: string) {
  return (['category', 'cuisine'] as const).flatMap(type => {
    const value = r[type];
    return value ? [{ name: value.name, path: '/' + lang + '/' + type + '/' + value.code.toLowerCase() }] : [];
  });
}

export function recipePage(r: RecipeDetails, path: string, alternates: string[], related: Card[]): Page {
  const t = i18n.t;
  const ru = r.locale === 'ru';
  const time = r.cookTimeMin ? r.cookTimeMin + ' ' + t('common.min') : '';
  const intro = r.description?.trim() !== r.title.trim() ? r.description?.trim() : '';
  const description = [r.title, time, r.nutrition && Math.round(r.nutrition.kcal) + ' ' + t('common.kcal'),
    intro || r.ingredients.slice(0, 5).map(i => i.name).join(', ')].filter(Boolean).join(' · ').slice(0, 160);
  const links = groups(r, r.locale);
  return { path, title: r.title, description, recipe: r, alternates, children: <>
    <article className="stack" data-recipe={r.id}>
      <div className="recipe-head">
        <div>
          <img className="hero" src={r.imageUrl!} alt={r.title} fetchPriority="high" />
          <PhotoCredit recipe={r} detailed />
        </div>
        <div className="stack">
          <div className="row">{links.map(g => <a key={g.path} href={g.path}>{g.name}</a>)} {time}</div>
          <h1>{r.title}</h1>
          {intro && <p>{intro}</p>}
          <div><h3>{t('recipe.nutritionPerServing')}</h3><MacroLine value={r.nutrition} /></div>
          {!!r.allergens.length && <p><b>{t('recipe.allergens')}</b> {r.allergens.map(a => t(`enums.allergen.${a}`)).join(', ')}</p>}
          {!!r.equipment.length && <p><b>{t('recipe.equipment')}</b> {r.equipment.map(e => e.name).join(', ')}</p>}
        </div>
      </div>
      <div className="directions">
        <section className="card">
          <h2>{t('recipe.ingredients')}</h2>
          <label className="inline">{t('common.servings')}
            <input id="servings" type="number" min="1" max="100" defaultValue="1" disabled className="short" />
          </label>
          <div id="amounts" aria-live="polite"><IngredientList items={r.ingredients} /></div>
          <p role="status" id="portion-status" />
        </section>
        <section className="card">
          <h2>{t('recipe.steps')}</h2>
          <ol className="steps">{r.steps.map(s => <li key={s.number}>{s.text}
            {s.durationMin && <small> · {s.durationMin} {t('common.min')}</small>}
            {s.imageUrl && <img alt="" loading="lazy" src={s.imageUrl} />}
          </li>)}</ol>
        </section>
      </div>
      {r.sourceUrl?.startsWith('https://') && <a className="small muted" href={r.sourceUrl} rel="noopener noreferrer">
        {ru ? 'Исходный рецепт' : 'Original recipe'} · {new URL(r.sourceUrl).hostname}</a>}
    </article>
    <a className="plan-link" data-plan="" href="/plans">{ru ? 'Составить меню на неделю' : 'Plan your week'} →</a>
    <aside data-placement="recipe" hidden />
    {!!related.length && <><h2>{ru ? 'Похожие рецепты' : 'Related recipes'}</h2><Cards items={related} />
      <aside data-placement="related" hidden /></>}
  </> };
}

export function infoPage(lang: Locale, type: 'privacy' | 'about', email: string, alternates: string[]): Page {
  const ru = lang === 'ru';
  const privacy = type === 'privacy';
  const title = privacy ? (ru ? 'Конфиденциальность' : 'Privacy') : (ru ? 'О SmartMeal' : 'About SmartMeal');
  const description = privacy
    ? (ru ? 'Как SmartMeal обрабатывает данные посетителей каталога.' : 'How SmartMeal handles visitor data in the recipe catalogue.')
    : (ru ? 'Подберите рецепт, пересчитайте порции и составьте меню на неделю.' : 'Find recipes, adjust portions and plan meals for your week.');
  return { path: '/' + lang + '/' + type, title, description, alternates, children: <section className="card stack">
    <h1>{title}</h1><p>{description}</p>
    {privacy ? <>
      <p>{ru ? 'Для показа страниц сервер получает IP-адрес и сведения о браузере. Язык приложения хранится в браузере. Для чтения рецептов аккаунт не нужен.'
        : 'Our server receives your IP address and browser information to deliver pages. Your browser stores the app language. Reading recipes requires no account.'}</p>
      <p>{ru ? 'Если включены дополнительные сервисы, Cookiebot сохраняет ваш выбор. С согласия на статистику Google Analytics получает сведения о просмотрах, регионе, устройстве, изменении порций, переходах в меню и регистрации. При согласии на рекламу Google AdSense может использовать cookies и идентификаторы для показа и измерения рекламы. Изменить выбор можно внизу страницы.'
        : 'When optional services are enabled, Cookiebot records your choices. With statistics consent, Google Analytics receives page views, region, device, serving changes, planner visits and sign-ups. With marketing consent, Google AdSense may use cookies and identifiers to serve and measure ads. Change your choices in the footer.'}</p>
      <a href="https://policies.google.com/technologies/partner-sites">{ru ? 'Как Google использует данные' : 'How Google uses data'}</a>
    </> : <p>{ru ? 'SmartMeal объединяет рецепты с расчётом пищевой ценности на порцию и планированием питания. Значения приблизительные. Проверяйте состав продуктов и аллергены перед приготовлением.'
      : 'SmartMeal combines recipes, estimated nutrition per serving and meal planning. Check ingredients and allergens before cooking.'}</p>}
    <a href={'mailto:' + email}>{email}</a>
  </section> };
}
