import { inject, type InjectionKey } from 'vue';

/** 公开目录和 multipart 上传也复用入口提供的请求，开发模拟不修改全局 fetch。 */
export const frontendRequestKey: InjectionKey<typeof fetch> = Symbol('frontend-request');
export function useFrontendRequest(): typeof fetch {
  return inject(frontendRequestKey, fetch);
}
