import { readFileSync } from 'node:fs';
import Fastify from 'fastify';
import { parse } from 'yaml';

interface Operation {
  security?: object[];
  parameters?: { name: string; in: string }[];
  requestBody?: object;
  responses: Record<string, { content?: Record<string, { schema: object }> }>;
}

/** The spec with every reference filled in, also those to catalog-service's spec. */
export const spec = load(new URL('../openapi/admin-api.yaml', import.meta.url)) as {
  paths: Record<string, Record<string, Operation>>;
};

function load(file: URL): unknown {
  const documents = new Map<string, unknown>();
  const read = (url: URL): unknown => {
    if (!documents.has(url.href)) {
      documents.set(url.href, parse(readFileSync(url, 'utf8')));
    }
    return documents.get(url.href);
  };
  const inline = (node: unknown, base: URL): unknown => {
    if (Array.isArray(node)) {
      return node.map((item) => inline(item, base));
    }
    if (typeof node !== 'object' || node === null) {
      return node;
    }
    if ('$ref' in node) {
      const target = new URL(node.$ref as string, base);
      const path = target.hash.slice(2).split('/');
      target.hash = '';
      const found = path.reduce<unknown>((value, key) => (value as Record<string, unknown>)[key], read(target));
      return inline(found, target);
    }
    return Object.fromEntries(Object.entries(node).map(([key, value]) => [key, inline(value, base)]));
  };
  return inline(read(file), file);
}

/** Throws unless the spec has this answer for the operation, with this content type and a schema that the body follows. */
export async function expectMatchesSpec(
  method: string,
  path: string,
  answer: { statusCode: number; headers: Record<string, unknown>; body: string },
): Promise<void> {
  const response = spec.paths[path]?.[method.toLowerCase()]?.responses[answer.statusCode];
  if (!response) {
    throw new Error(`The spec has no ${answer.statusCode} answer for ${method} ${path}`);
  }
  if (!response.content) {
    if (answer.body !== '') {
      throw new Error('The spec has no body for this answer');
    }
    return;
  }
  const contentType = String(answer.headers['content-type']).split(';')[0] ?? '';
  const schema = response.content[contentType]?.schema;
  if (!schema) {
    throw new Error(`The spec has no ${contentType} for this answer`);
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
