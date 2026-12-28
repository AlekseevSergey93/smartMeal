import { createRoot } from 'react-dom/client';
import type { RecipeIngredientView } from '../api/types';
import { IngredientList } from '../components/IngredientList';
import i18n from '../i18n';
import { event, publishedPage } from './measurement';
import { ConsentControls } from './ConsentControls';

const lang = document.documentElement.lang;
void i18n.changeLanguage(lang);
publishedPage();
const controls = document.getElementById('consent');
if (controls) createRoot(controls).render(<ConsentControls />);
for (const link of document.querySelectorAll<HTMLAnchorElement>('[data-plan], [data-search], a[href="/register"]')) {
  link.addEventListener('click', () => {
    try { localStorage.setItem('smartmeal.language', lang); } catch { /* storage disabled */ }
    if (link.hasAttribute('data-plan')) event('open_planner');
  });
}

function portions(input: HTMLInputElement, id: string) {
  const amounts = document.getElementById('amounts')!;
  const status = document.getElementById('portion-status')!;
  let root: ReturnType<typeof createRoot> | undefined;
  let previous: AbortController | undefined;
  let shown = 1;
  input.disabled = false;
  input.addEventListener('change', async () => {
    previous?.abort();
    status.textContent = '';
    if (!input.validity.valid || !input.value) {
      input.value = String(shown);
      return;
    }
    const controller = new AbortController();
    previous = controller;
    const value = input.valueAsNumber;
    status.textContent = i18n.t('common.loading');
    try {
      const response = await fetch('/api/v1/recipes/' + id + '/ingredients?servings=' + value, {
        headers: { 'Accept-Language': lang }, signal: controller.signal,
      });
      if (!response.ok) throw Error();
      const items: RecipeIngredientView[] = await response.json();
      if (controller.signal.aborted) return;
      root ??= createRoot(amounts);
      root.render(<IngredientList items={items} />);
      status.textContent = '';
      shown = value;
      event('change_servings');
    } catch {
      if (controller.signal.aborted) return;
      input.value = String(shown);
      status.textContent = i18n.t('errors.network');
    }
  });
}

const id = document.querySelector<HTMLElement>('[data-recipe]')?.dataset.recipe;
if (id) portions(document.querySelector<HTMLInputElement>('#servings')!, id);
