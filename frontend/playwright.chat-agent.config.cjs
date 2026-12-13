const config = require('./playwright.workspace.config.cjs');
module.exports = { ...config, testMatch: /(?:chat-agent|business-sql|workspace)\.spec\.cjs$/ };
