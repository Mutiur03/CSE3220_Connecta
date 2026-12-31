import { validateStockQuantity } from "../product/stock-validation";

export const ORDER_FIELD_MAX_LENGTH = {
  customerName: 100,
  phone: 30,
  address: 500,
};

export type OrderValues = Record<
  "productId" | "quantity" | "customerName" | "phone" | "address",
  string
>;

export function readOrder(formData: FormData): OrderValues {
  const field = (name: string) => String(formData.get(name) ?? "").trim();
  return {
    productId: field("productId"),
    quantity: field("quantity"),
    customerName: field("customerName"),
    phone: field("phone"),
    address: field("address"),
  };
}

const text = (value: string, max: number, missing: string) => {
  if (!value) return missing;
  return value.length > max ? `Use at most ${max} characters.` : undefined;
};

export function validateOrder(values: OrderValues) {
  const errors = {
    productId: values.productId ? undefined : "Choose a product.",
    quantity: validateStockQuantity("ISSUE", values.quantity),
    customerName: text(
      values.customerName,
      ORDER_FIELD_MAX_LENGTH.customerName,
      "Enter the customer's name.",
    ),
    phone: text(
      values.phone,
      ORDER_FIELD_MAX_LENGTH.phone,
      "Enter a phone number.",
    ),
    address: text(
      values.address,
      ORDER_FIELD_MAX_LENGTH.address,
      "Enter a delivery address.",
    ),
  };
  return Object.values(errors).some(Boolean) ? errors : undefined;
}
