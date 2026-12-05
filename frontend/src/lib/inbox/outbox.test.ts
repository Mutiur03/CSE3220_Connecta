// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { addToOutbox, loadOutbox, outboxKey, removeFromOutbox } from "./outbox";

const key = outboxKey("o", "c1");
const entry = (id: string, text = id) => ({ id, text, at: 1 });

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe("outbox", () => {
  it("adds entries in order and removes them by id", () => {
    addToOutbox(key, entry("a"));
    addToOutbox(key, entry("b"));
    expect(loadOutbox(key).map((e) => e.id)).toEqual(["a", "b"]);
    removeFromOutbox(key, ["a"]);
    expect(loadOutbox(key).map((e) => e.id)).toEqual(["b"]);
    removeFromOutbox(key, ["b"]);
    expect(localStorage.getItem(key)).toBeNull();
  });

  it("keeps each conversation and organization apart", () => {
    addToOutbox(key, entry("a"));
    expect(loadOutbox(outboxKey("o", "c2"))).toEqual([]);
    expect(loadOutbox(outboxKey("o2", "c1"))).toEqual([]);
  });

  it("reads bad data as an empty list and skips malformed entries", () => {
    localStorage.setItem(key, "{not json");
    expect(loadOutbox(key)).toEqual([]);
    localStorage.setItem(key, '{"a":1}');
    expect(loadOutbox(key)).toEqual([]);
    localStorage.setItem(key, JSON.stringify([entry("a"), { id: 1 }, null]));
    expect(loadOutbox(key)).toEqual([entry("a")]);
  });

  it("never throws when storage does", () => {
    const boom = () => {
      throw new Error("quota");
    };
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(boom);
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(boom);
    vi.spyOn(Storage.prototype, "removeItem").mockImplementation(boom);
    expect(() => addToOutbox(key, entry("a"))).not.toThrow();
    expect(() => removeFromOutbox(key, ["a"])).not.toThrow();
    expect(loadOutbox(key)).toEqual([]);
  });
});
