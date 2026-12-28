import type { Locale } from '../src/api/types';

// Keep the policy readable before the catalogue ships, without fetching even its assets.
export const privacyStyle = `
  body { margin: 0; color: #39312a; background: #fffefa; font: 1.0625rem/1.65 system-ui, sans-serif; overflow-wrap: anywhere }
  header, main { max-width: 44rem; margin: auto; padding: 1rem clamp(1.25rem, 5vw, 3rem) }
  header { display: flex; flex-wrap: wrap; align-items: center; gap: 1rem; border-bottom: 1px solid #ebe2d4 }
  a { color: #4e3629; text-underline-offset: .2em }
  .brand, h1, h2 { font: italic bold 1.65rem/1.25 Georgia, serif; text-wrap: balance }
  .brand { text-decoration: none }
  .topbar-end { margin-left: auto; display: flex; gap: 1rem }
  [aria-current] { text-decoration: none; font-weight: bold }
  h1 { font-size: clamp(1.8rem, 5vw, 2.6rem) }
  h2 { margin: 1.5em 0 .4em; font-size: 1.4rem }
  p { margin: .6em 0 }
  main { padding-bottom: 4rem }
`;

export function PrivacyPolicy({ lang, email }: { lang: Locale; email: string }) {
  const ru = lang === 'ru';
  return <>
    <p>{ru ? 'Оператор сервиса — SmartMeal. По вопросам об обработке данных пишите на '
      : 'SmartMeal operates this service. For questions about your data, email '}
      <a href={'mailto:' + email}>{email}</a>.</p>
    <h2>{ru ? 'Просмотр рецептов' : 'Browsing recipes'}</h2>
    <p>{ru ? 'Рецепты можно читать без регистрации. Чтобы открыть страницу, найти рецепт или пересчитать порции, браузер передаёт серверу ваш IP-адрес, сведения о браузере и параметры запроса. Мы используем эти данные для ответа на запрос и защиты сайта от перегрузки.'
      : 'You can read recipes without an account. When you visit a page, search for recipes or change the serving size, your browser sends your IP address, browser information and request details to our server. We use them to respond and to limit excessive traffic.'}</p>
    <h2>{ru ? 'Аккаунт, меню и покупки' : 'Account, meal plans and shopping lists'}</h2>
    <p>{ru ? 'При регистрации мы сохраняем адрес электронной почты, хеш пароля и выбранный язык. Для расчёта пищевых целей мы используем указанные в профиле пол, дату рождения, рост, вес, уровень активности и цель.'
      : 'When you register, we store your email address, a hash of your password and your language preference. We use the sex, date of birth, height, weight, activity level and goal you enter in your profile to calculate nutrition targets.'}</p>
    <p>{ru ? 'Указанные аллергии, исключённые продукты, предпочтения и бюджет помогают подобрать блюда. Мы сохраняем профиль, меню и списки покупок в вашем аккаунте, чтобы вы могли вернуться к ним. Выход из аккаунта завершает сеанс на этом устройстве и сохраняет эти данные.'
      : 'We use allergies, food exclusions, preferences and budget you provide to suggest meals. We save your profile, meal plans and shopping lists in your account so you can return to them. Signing out ends the session on this device and keeps your saved data.'}</p>
    <h2>{ru ? 'Файлы cookie и память браузера' : 'Cookies and browser storage'}</h2>
    <p>{ru ? 'Приложение запоминает язык в локальном хранилище браузера до смены языка или очистки данных сайта. После входа файл cookie smartmeal_refresh поддерживает сеанс до 30 дней с последнего обновления. При выходе мы удаляем этот файл.'
      : 'The app stores your language in your browser until you change it or clear site data. After you sign in, the smartmeal_refresh cookie keeps your session active for up to 30 days after the last renewal. We remove this cookie when you sign out.'}</p>
    <h2>{ru ? 'Статистика и реклама' : 'Analytics and advertising'}</h2>
    <p>{ru ? 'На этой странице нет скриптов аналитики и рекламы. Там, где доступна статистика, мы загружаем Google Analytics только с вашего разрешения. Срок действия файлов cookie аналитики ограничен 180 днями.'
      : 'This page runs no analytics or advertising scripts. Where analytics is available, we load Google Analytics only with your permission. We limit the lifetime of analytics cookies to 180 days.'}</p>
    <p>{ru ? 'Google может получать сведения об устройстве, примерном регионе, просмотренных страницах, пересчёте порций, переходе к планированию, регистрации, создании и подтверждении меню и готовности списка покупок. Мы исключаем из этих событий поисковые запросы, email, данные профиля, бюджет, состав меню и покупок.'
      : 'Google may receive your device information, approximate region, page views, serving changes, planner visits, sign-ups, meal plan creation and confirmation, and when a shopping list is ready. We exclude search terms, email, profile details, budget, meals and shopping list contents from these events.'}</p>
    <p>{ru ? 'Согласие на статистику не включает рекламу. Если вы разрешите персонализированную рекламу, Google и его рекламные партнёры могут использовать файлы cookie для подбора объявлений с учётом посещений этого и других сайтов.'
      : 'Analytics consent does not enable advertising. If you allow personalised ads, Google and its advertising partners may use cookies to select ads based on your visits to this and other sites.'}</p>
    <p>{ru ? 'Отказ не ограничивает возможности сайта. Изменить выбор или отозвать согласие можно внизу страницы, где доступна кнопка «Настройки cookies».'
      : 'Declining does not limit site features. To change your choice or withdraw consent, use Cookie settings at the bottom of pages that offer this option.'}</p>
    <p><a href="https://policies.google.com/technologies/partner-sites" rel="noreferrer">{ru ? 'Как Google использует данные' : 'How Google uses data'}</a>
      {' · '}<a href="https://myadcenter.google.com/" rel="noreferrer">{ru ? 'Настройки рекламы Google' : 'Google ad settings'}</a></p>
    <h2>{ru ? 'Обращения' : 'Your requests'}</h2>
    <p>{ru ? 'Чтобы получить копию данных, исправить или удалить их, напишите на '
      : 'To request a copy, correction or deletion of your data, email '}
      <a href={'mailto:' + email}>{email}</a>{ru ? '. Для ответа нам нужны ваш адрес и текст обращения. Не присылайте пароль или коды входа.'
        : '. We use your email address and message to respond. Please leave out passwords and sign-in codes.'}</p>
  </>;
}
