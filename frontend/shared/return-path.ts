/**
 * 登录或注册成功后回到的站内位置。
 * 只接受同源相对路径，拒绝协议相对地址、外站地址和带协议的值，避免开放重定向。
 */
export function safeReturnPath(value: string | null | undefined): string | null {
  if (!value) {
    return null;
  }
  const candidate = value.trim();
  if (!candidate.startsWith('/') || candidate.startsWith('//') || candidate.startsWith('/\\')) {
    return null;
  }
  if (candidate.includes('\\') || candidate.includes('\n') || candidate.includes('\r')) {
    return null;
  }
  if (/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(candidate)) {
    return null;
  }
  return candidate;
}

/** 读取当前地址中的站内返回位置，来源参数被污染时直接忽略。 */
export function returnPathFromLocation(search: string, hash: string): string | null {
  const fromQuery = new URLSearchParams(search).get('return');
  if (fromQuery) {
    return safeReturnPath(fromQuery);
  }
  // 管理后台的 #/fulfillment 等是 SPA 路由，不能当作整页跳转目标；仅商城页面路径做 hash 回退。
  const fromHash = hash.startsWith('#') ? hash.slice(1) : hash;
  return fromHash.startsWith('/shop/') ? safeReturnPath(fromHash) : null;
}
