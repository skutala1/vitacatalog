import type { DietaryTag, ProductForm, Variant } from './api.ts';

export const FORM_LABELS: Record<ProductForm, string> = {
  capsule: 'Capsules',
  softgel: 'Softgels',
  tablet: 'Tablets',
  gummy: 'Gummies',
  powder: 'Powder',
  liquid: 'Liquid',
};

export const TAG_LABELS: Record<DietaryTag, string> = {
  vegan: 'Vegan',
  vegetarian: 'Vegetarian',
  gluten_free: 'Gluten free',
  dairy_free: 'Dairy free',
  soy_free: 'Soy free',
};

const numbers = new Intl.NumberFormat('en');

export function packSize({ packQuantity, packUnit }: Variant): string {
  return `${numbers.format(packQuantity)} ${packUnit}`;
}

export function servings({ servingsPerContainer }: Variant): string {
  return servingsPerContainer === null ? 'Not stated' : numbers.format(servingsPerContainer);
}
