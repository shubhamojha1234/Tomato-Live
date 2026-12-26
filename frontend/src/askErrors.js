export const unavailable =
  "I couldn’t verify that response. Please try again or use the usual screen.";
export function replyError(err) {
  const status = err?.response?.status;
  if (status === 401) return "Your session expired. Sign in again to continue.";
  if (status === 403 || status === 404)
    return "I couldn’t find that in your account. Check the selection and try again.";
  if (status === 429)
    return "Too many requests. Wait a moment, then try again.";
  const detail = err?.response?.data?.error?.message;
  if (
    status >= 400 &&
    status < 500 &&
    typeof detail === "string" &&
    detail.trim()
  )
    return detail.trim().slice(0, 300);
  if (status >= 500 || err?.isAxiosError)
    return "Tomato isn’t responding right now. I couldn’t verify the result. Check your cart or orders before retrying.";
  return unavailable;
}
export function safeAnswer(value) {
  return typeof value?.text === "string" && value.text.trim()
    ? value
    : { text: unavailable };
}
