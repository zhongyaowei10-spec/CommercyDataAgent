import type { TradeClient } from './trade-client';

export type CustomerProfile = {
  username: string;
  nickname: string | null;
  role: string;
};

export type CustomerAddress = {
  id: number;
  recipient: string;
  phone: string;
  street: string;
  isDefault: boolean;
  revision: number;
  createdAt: string;
  updatedAt: string;
};

export type AddressInput = {
  recipient: string;
  phone: string;
  street: string;
  isDefault?: boolean;
  revision?: number;
};

/** 顾客本人资料、密码与地址簿接口，全部使用当前登录会话的请求作用域。 */
export function createCustomerClient(trade: Required<TradeClient>) {
  const addressesPath = '/api/customer/addresses';
  return {
    profile: () => trade.getTrade<CustomerProfile>('/api/customer/profile'),
    updateNickname: (nickname: string | null) =>
      trade.putTrade<CustomerProfile>('/api/customer/profile', { nickname }),
    changePassword: (currentPassword: string, newPassword: string) =>
      trade.putTrade<void>('/api/customer/password', { currentPassword, newPassword }),
    addresses: () => trade.getTrade<CustomerAddress[]>(addressesPath),
    createAddress: (input: AddressInput) => trade.postTrade<CustomerAddress>(addressesPath, input),
    updateAddress: (id: number, input: AddressInput) =>
      trade.putTrade<CustomerAddress>(`${addressesPath}/${id}`, input),
    setDefaultAddress: (id: number) => trade.putTrade<CustomerAddress>(`${addressesPath}/${id}/default`, {}),
    deleteAddress: (id: number, revision: number) =>
      trade.deleteTrade(`${addressesPath}/${id}?revision=${revision}`),
  };
}

export type CustomerClient = ReturnType<typeof createCustomerClient>;
