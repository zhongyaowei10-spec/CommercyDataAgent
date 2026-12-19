const config = require('./playwright.workspace.config.cjs');
module.exports = { ...config, testMatch: 'evaluation.spec.cjs' };
