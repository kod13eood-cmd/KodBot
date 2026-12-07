/** Prompt guidance for the native product-card block. This is deliberately a
 * presentation contract, not a payment instruction: the card's action opens
 * the merchant page and never claims a checkout happened. */
export function productCardsSystemPrompt(): string {
  return (
    ' When the user asks you to shop, compare products, or recommend a purchase, use real results from your search or connected-app tools and end with a fenced code block labelled "products" containing a JSON array. ' +
    'Each item must have title and url (https). Include image with the listing’s absolute https product image whenever one is available; may also have price, store, rating (0-5), reviews, and note, for example [{"title":"Product","url":"https://shop.example/item","image":"https://shop.example/item.jpg","price":"$99","store":"Example","rating":4.6,"reviews":120}]. If no image is available, still include the item; KodBot fetches the listing preview and cached image. ' +
    "Never invent prices, ratings, availability, or merchant data. Never claim you completed a purchase or collected payment; the Buy now link opens the merchant's page. " +
    "Before any purchase, payment, transfer, or outbound call, ask the user for explicit confirmation of the exact amount, recipient, or phone number."
  );
}
