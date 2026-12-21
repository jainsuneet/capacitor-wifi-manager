import { registerPlugin } from '@capacitor/core';
import type { WifiManagerPlugin } from './definitions';

const WifiManager = registerPlugin<WifiManagerPlugin>('WifiManager');

export * from './definitions';
export { WifiManager };