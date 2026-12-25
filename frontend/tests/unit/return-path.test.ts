import { returnPathFromLocation, safeReturnPath } from '../../shared/return-path';

test('只接受同源相对路径作为返回位置', () => {
  expect(safeReturnPath('/shop/index.html#product=1')).toBe('/shop/index.html#product=1');
  expect(safeReturnPath('  /shop/  ')).toBe('/shop/');
  expect(safeReturnPath('/admin/#/fulfillment')).toBe('/admin/#/fulfillment');
});

test('拒绝外站地址、协议相对地址与带协议的值', () => {
  for (const rejected of [null, undefined, '', '   ', 'https://evil.example/', '//evil.example/', '/\\evil.example',
    'http:/shop', 'javascript:alert(1)', 'shop/index.html', '/shop\n/evil', '/shop\\evil']) {
    expect(safeReturnPath(rejected as string | null)).toBeNull();
  }
});

test('地址参数优先，未提供时回退到 hash', () => {
  expect(returnPathFromLocation('?return=%2Fshop%2F%23product%3D2', '#/shop/')).toBe('/shop/#product=2');
  expect(returnPathFromLocation('', '#/shop/index.html')).toBe('/shop/index.html');
  expect(returnPathFromLocation('?return=https%3A%2F%2Fevil.example', '#/shop/')).toBeNull();
  expect(returnPathFromLocation('', '#orders')).toBeNull();
  expect(returnPathFromLocation('', '#/fulfillment')).toBeNull();
});
