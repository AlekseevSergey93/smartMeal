import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it } from 'vitest';
import { setLanguage } from '../i18n';
import { recipe } from '../test/fixtures';
import { PhotoCredit } from './PhotoCredit';
import { RecipeCard } from './RecipeCard';

const alternative = {
  ...recipe('photo', 'Mango lassi'), imageUrl: '/media/commons/example.webp',
  photoCredit: {
    title: 'File:Example.jpg', page: 'https://commons.wikimedia.org/wiki/File:Example.jpg',
    author: 'A. Photographer', license: 'CC BY 4.0',
    licenseUrl: 'https://creativecommons.org/licenses/by/4.0/', provider: 'Openverse',
  },
};
beforeEach(() => setLanguage('en'));

it('credits the image on the card separately from the recipe link', () => {
  render(<MemoryRouter><RecipeCard recipe={alternative} /></MemoryRouter>);
  expect(screen.getByText('A. Photographer')).toHaveAttribute('href', alternative.photoCredit.page);
  expect(screen.getByText('CC BY 4.0')).toHaveAttribute('href', alternative.photoCredit.licenseUrl);
  expect(screen.getByText('Mango lassi')).toHaveAttribute('href', '/recipes/photo');
});

it('discloses conversions and origin only when the illustration is visible', () => {
  const view = render(<PhotoCredit recipe={alternative} detailed />);
  expect(screen.getByText(/Converted to WebP/)).toBeInTheDocument();
  expect(screen.getByText(/does not endorse/)).toBeInTheDocument();
  view.rerender(<PhotoCredit recipe={{ ...alternative, imageUrl: null }} detailed />);
  expect(view.container).toBeEmptyDOMElement();
});
