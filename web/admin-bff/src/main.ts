import { readConfig } from './config.ts';
import { startServer } from './server.ts';

await startServer(readConfig(process.env));
