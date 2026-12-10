module.exports = {
  testEnvironment: 'node',
  roots: ['<rootDir>/tests/unit'],
  transform: { '^.+\\.ts$': ['ts-jest', { tsconfig: { target: 'ES2022', esModuleInterop: true, lib: ['ES2022', 'DOM'] } }] },
};
