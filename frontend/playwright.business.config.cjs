const config = require('./playwright.workspace.config.cjs');
module.exports = { ...config, testMatch: 'business-sql.spec.cjs' };
