import type { LifecycleState, Product, Variant } from './api.ts';

export const STATE_LABELS: Record<LifecycleState, string> = {
  draft: 'Draft',
  active: 'Active',
  discontinued: 'Discontinued',
};

export const FORM_LABELS: Record<Product['form'], string> = {
  capsule: 'Capsules',
  softgel: 'Softgels',
  tablet: 'Tablets',
  gummy: 'Gummies',
  powder: 'Powder',
  liquid: 'Liquid',
};

export const TAG_LABELS: Record<NonNullable<Product['dietaryTags']>[number], string> = {
  vegan: 'Vegan',
  vegetarian: 'Vegetarian',
  gluten_free: 'Gluten free',
  dairy_free: 'Dairy free',
  soy_free: 'Soy free',
};

export const UNIT_LABELS: Record<Variant['packUnit'], string> = { count: 'count', g: 'g', ml: 'ml' };

/** The keys of a label list, with their own type. */
export const keysOf = <K extends string>(labels: Record<K, string>) => Object.keys(labels) as K[];

const dates = new Intl.DateTimeFormat('en', { dateStyle: 'medium', timeStyle: 'short' });
export const formatDate = (value: string) => dates.format(new Date(value));
