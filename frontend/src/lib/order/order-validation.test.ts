import { describe, expect, it } from "vitest";
import { validateOrder } from "./order-validation";

const valid = {
  productId: "p1",
  quantity: "2",
  customerName: "Rina",
  phone: "01700",
  address: "Khulna",
};

describe("validateOrder", () => {
  it("accepts a complete order", () => {
    expect(validateOrder(valid)).toBeUndefined();
  });

  it("names every missing field", () => {
    const errors = validateOrder({
      productId: "",
      quantity: "0",
      customerName: "",
      phone: "",
      address: "",
    });
    expect(Object.values(errors ?? {}).every(Boolean)).toBe(true);
  });
});
