import { TradeError, type TradeClient } from './trade-client';

export type MediaAsset = { id: number; url: string; format: string; width: number; height: number;
  byteSize: number; status: string };
export type MediaItem = { assetId: number; url: string; format: string; width: number; height: number;
  position: number; primary: boolean };
export type ProductMedia = { productId: number; revision: number; items: MediaItem[] };
export type MediaSelection = { assetId: number; position: number; primary: boolean };

const base = '/api/admin/business';

/** 图片上传使用 multipart，其余操作复用会话客户端；错误文案统一来自 problem detail。 */
export function createMediaClient(client: TradeClient, request: typeof fetch = fetch) {
  async function problem(response: Response): Promise<TradeError> {
    const detail = await response.json().catch(() => null);
    return new TradeError(response.status, detail?.detail ?? '图片操作失败，请重试。');
  }
  return {
    async upload(file: File): Promise<MediaAsset> {
      const csrf = await client.getTrade<{ headerName: string; token: string }>('/api/auth/csrf');
      const form = new FormData();
      form.append('file', file, file.name);
      const response = await request('/api/admin/business/media', {
        method: 'POST', credentials: 'same-origin', headers: { [csrf.headerName]: csrf.token }, body: form,
      });
      if (!response.ok) throw await problem(response);
      return response.json();
    },
    list: (productId: number) => client.getTrade<ProductMedia>(base + '/products/' + productId + '/media'),
    save: (productId: number, revision: number, items: MediaSelection[]) =>
      client.putTrade<ProductMedia>(base + '/products/' + productId + '/media', { revision, items }),
    cleanup: (assetId: number) => client.deleteTrade('/api/admin/media/' + assetId),
  };
}
