export type PublicCategory = { id: number; name: string; code: string };
export type PublicProductCard = {
  productId: number; name: string; categoryId: number; categoryName: string;
  primaryImageUrl: string; minPrice: number; availableQuantity: number;
};
export type PublicSkuOption = {
  skuId: number; skuCode: string; name: string; specification: string;
  unitPrice: number; availableQuantity: number; soldOut: boolean;
};
export type PublicProductDetail = {
  productId: number; name: string; description: string; categoryName: string;
  imageUrls: string[]; skus: PublicSkuOption[];
};
export type PublicProductPage = {
  items: PublicProductCard[]; total: number; offset: number; limit: number;
};

/** 游客目录客户端：全部是公开 GET，不携带会话或 CSRF。 */
export function createStorefrontClient(request: typeof fetch = fetch) {
  async function read<T>(path: string): Promise<T> {
    const response = await request(path, { credentials: 'same-origin' });
    if (!response.ok) throw new Error(response.status === 400 ? '查询参数无效，请重试。' : '商品目录暂不可用，请重试。');
    return response.json();
  }
  return {
    categories: () => read<PublicCategory[]>('/api/public/catalog/categories'),
    weeklyRecommendations: ()=>read<PublicProductCard[]>('/api/public/catalog/weekly-recommendations'),
    products: (keyword: string, categoryId: number | null, offset: number, limit = 12) => {
      const query = new URLSearchParams({ offset: String(offset), limit: String(limit) });
      if (keyword.trim()) query.set('keyword', keyword.trim());
      if (categoryId !== null) query.set('categoryId', String(categoryId));
      return read<PublicProductPage>('/api/public/catalog/products?' + query.toString());
    },
    detail: (productId: number) => read<PublicProductDetail>('/api/public/catalog/products/' + productId),
  };
}
