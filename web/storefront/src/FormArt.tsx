import type { ReactNode } from 'react';
import type { ProductForm } from './api.ts';

// The catalog has no product photos, so each form gets a drawing. It repeats what the text says: hidden from
// screen readers. Colors come from styles.css.
const SHAPES: Record<ProductForm, ReactNode> = {
  capsule: (
    <g transform="rotate(-38 100 75)">
      <path className="art-a" d="M100 49H62a26 26 0 0 0 0 52h38z" />
      <path className="art-b" d="M100 49h38a26 26 0 0 1 0 52h-38z" />
    </g>
  ),
  softgel: (
    <g transform="rotate(-24 100 75)">
      <ellipse className="art-a" cx="100" cy="75" rx="58" ry="33" />
      <path className="art-c" d="M60 66c9-13 25-18 42-18" />
    </g>
  ),
  tablet: (
    <g>
      <circle className="art-b" cx="106" cy="81" r="42" />
      <circle className="art-a" cx="100" cy="75" r="42" />
      <path className="art-c" d="M71 104l58-58" />
    </g>
  ),
  gummy: (
    <g>
      <path className="art-b" d="M54 104c0-44 14-66 34-66s34 22 34 66q0 8-8 8H62q-8 0-8-8z" />
      <path className="art-a" d="M86 110c0-36 12-54 30-54s30 18 30 54q0 8-8 8H94q-8 0-8-8z" />
    </g>
  ),
  powder: (
    <g>
      <path className="art-a" d="M34 114c24-4 40-58 66-58s42 54 66 58z" />
      <path className="art-b" d="M72 114c16-3 26-32 42-32s30 29 52 32z" />
    </g>
  ),
  liquid: (
    <g>
      <path className="art-a" d="M100 26c22 30 34 48 34 64a34 34 0 0 1-68 0c0-16 12-34 34-64z" />
      <path className="art-c" d="M82 92a18 18 0 0 0 16 18" />
    </g>
  ),
};

export function FormArt({ form }: { form: ProductForm }) {
  return (
    <div className={`art art-${form}`} aria-hidden="true">
      <svg viewBox="0 0 200 150">{SHAPES[form]}</svg>
    </div>
  );
}
