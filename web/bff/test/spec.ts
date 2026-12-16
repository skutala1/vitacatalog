import { readFileSync } from 'node:fs';
import Fastify from 'fastify';
import { parse } from 'yaml';

interface Response {
  $ref?: string;
  content?: Record<string, { schema: object }>;
}
interface Spec {
  paths: Record<string, Record<string, { responses: Record<string, Response> }>>;
}

export const spec = parse(readFileSync(new URL('../openapi/bff-api.yaml', import.meta.url), 'utf8')) as Spec;

function resolve(ref: string): unknown {
  return ref
    .slice(2)
    .split('/')
    .reduce<unknown>((node, key) => (node as Record<string, unknown>)[key], spec);
}

function inline(node: unknown): unknown {
  if (Array.isArray(node)) {
    return node.map(inline);
  }
  if (typeof node !== 'object' || node === null) {
    return node;
  }
  if ('$ref' in node) {
    return inline(resolve(node.$ref as string));
  }
  return Object.fromEntries(Object.entries(node).map(([key, value]) => [key, inline(value)]));
}

/** Throws unless the spec has this answer for the operation, with this content type and a schema that the body follows. */
export async function expectMatchesSpec(
  path: string,
  answer: { statusCode: number; headers: Record<string, unknown>; body: string },
): Promise<void> {
  const response = inline(spec.paths[path]?.['get']?.responses[answer.statusCode]) as Response | undefined;
  const contentType = String(answer.headers['content-type']).split(';')[0] ?? '';
  const schema = response?.content?.[contentType]?.schema;
  if (!schema) {
    throw new Error(`The spec has no ${answer.statusCode} ${contentType} answer for ${path}`);
  }
  // Fastify brings a JSON Schema validator, so the tests don't need one of their own.
  const validator = Fastify({
    ajv: { customOptions: { coerceTypes: false, removeAdditional: false, useDefaults: false, strict: false } },
  });
  validator.post('/', { schema: { body: schema } }, () => 'ok');
  const result = await validator.inject({
    method: 'POST',
    url: '/',
    headers: { 'content-type': 'application/json' },
    payload: answer.body,
  });
  if (result.statusCode !== 200) {
    throw new Error(`The answer doesn't follow the spec: ${result.body}`);
  }
}
