// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** Thrown by a Reader when the value breaks the contract. */
export class ContractViolation extends Error {}

/** Checks one JSON-decoded value and returns it typed; throws ContractViolation when it breaks the contract. */
export type Reader<T> = (value: unknown) => T;

type Fields = Record<string, unknown>;
type Shape = Readonly<Record<string, Reader<unknown>>>;
type Members<S extends Shape> = { readonly [Key in keyof S]: ReturnType<S[Key]> };

/** The id of an entity of Ren Football, a lowercase UUID. */
export const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** An ISO 8601 instant in UTC. */
export const INSTANT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;

/** `value` as an object with every one of `required` and nothing outside `members`. */
export function object(value: unknown, members: readonly string[], required: readonly string[]): Fields {
  if (typeof value !== "object" || value === null || Array.isArray(value)) throw new ContractViolation("not an object");
  const fields = value as Fields;
  if (Object.keys(fields).some((key) => !members.includes(key))) throw new ContractViolation("unexpected member");
  if (required.some((key) => fields[key] === undefined)) throw new ContractViolation("missing member");
  return fields;
}

/** `value` as a non-empty string that matches `pattern`, when there is one. */
export function text(value: unknown, pattern?: RegExp): string {
  if (typeof value !== "string" || value.length === 0) throw new ContractViolation("not a non-empty string");
  if (pattern !== undefined && !pattern.test(value)) throw new ContractViolation("malformed string");
  return value;
}

/** `value` as an integer from `minimum` to `maximum`. */
export function integer(value: unknown, minimum: number, maximum = Number.MAX_SAFE_INTEGER): number {
  if (typeof value !== "number" || !Number.isInteger(value) || value < minimum || value > maximum) {
    throw new ContractViolation("integer out of range");
  }
  return value;
}

/** `value` as a finite number, not less than `minimum`. */
export function number(value: unknown, minimum = Number.NEGATIVE_INFINITY): number {
  if (typeof value !== "number" || !Number.isFinite(value) || value < minimum) {
    throw new ContractViolation("number out of range");
  }
  return value;
}

/** A Reader of exactly one of `literals`. */
export function oneOf<const Literal extends string | number | boolean>(...literals: Literal[]): Reader<Literal> {
  return (value) => {
    const found = literals.find((literal) => literal === value);
    if (found === undefined) throw new ContractViolation("unknown value");
    return found;
  };
}

/** Reads a flag, which the contracts only carry when it is true. */
export const flag: Reader<true> = oneOf(true);

/** `value` as an array whose items `item` reads. */
export function list<Item>(value: unknown, item: Reader<Item>): Item[] {
  if (!Array.isArray(value)) throw new ContractViolation("not an array");
  return value.map((entry) => item(entry));
}

/** The member `key` read from `value`, to spread into an object, or nothing when `value` is undefined. */
export function optional<Key extends string, T>(
  key: Key,
  value: unknown,
  read: Reader<T>,
): { readonly [K in Key]?: T } {
  return value === undefined ? {} : ({ [key]: read(value) } as { readonly [K in Key]?: T });
}

/** A Reader of an object with every member of `required`, any of `optionals` and no other. */
export function record<Required extends Shape, Optionals extends Shape>(
  required: Required,
  optionals: Optionals,
): Reader<Members<Required> & Partial<Members<Optionals>>> {
  const readers: Shape = { ...optionals, ...required };
  const members = Object.keys(readers);
  const mandatory = Object.keys(required);
  return (value) => {
    const fields = object(value, members, mandatory);
    return Object.fromEntries(
      Object.entries(readers).flatMap(([key, read]) => (fields[key] === undefined ? [] : [[key, read(fields[key])]])),
    ) as Members<Required> & Partial<Members<Optionals>>;
  };
}

/** `read`, but answering `null` in place of throwing ContractViolation. */
export function orNull<T>(read: Reader<T>): (value: unknown) => T | null {
  return (value) => {
    try {
      return read(value);
    } catch (error) {
      if (error instanceof ContractViolation) return null;
      throw error;
    }
  };
}
