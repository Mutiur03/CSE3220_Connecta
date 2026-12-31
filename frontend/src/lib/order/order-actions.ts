"use server";

import { revalidatePath } from "next/cache";
import { getAccessToken } from "../auth/session";
import type { OrgActionState } from "../org/org-actions";
import { actionErrorMessage } from "../org/org-errors";
import { SHORT_STOCK_MESSAGE } from "../product/stock-validation";
import { ApiError } from "../shared/api";
import * as orderApi from "./order-api";
import { readOrder, validateOrder } from "./order-validation";

const UNPROCESSABLE = 422;

export async function placeOrder(
  orgId: string,
  conversationId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const values = readOrder(formData);
  const errors = validateOrder(values);
  if (errors) return { errors, values };

  const threadPath = `/organizations/${orgId}/inbox/${conversationId}`;
  const accessToken = await getAccessToken(threadPath);
  try {
    await orderApi.createOrder(accessToken, orgId, conversationId, {
      ...values,
      quantity: Number(values.quantity),
    });
  } catch (error) {
    if (error instanceof ApiError && error.status === UNPROCESSABLE)
      return { errors: { quantity: SHORT_STOCK_MESSAGE }, values };
    return { message: actionErrorMessage(error), values };
  }
  revalidatePath(threadPath);
  return { notice: "Order placed. Stock issued." };
}
