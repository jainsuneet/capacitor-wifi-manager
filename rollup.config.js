module.exports = {
  input: 'dist/esm/index.js',
  output: [
    { file: 'dist/plugin.cjs.js', format: 'cjs', sourcemap: true },
    {
      file: 'dist/plugin.js',
      format: 'iife',
      name: 'WifiManager',
      globals: { '@capacitor/core': 'Capacitor' },
      sourcemap: true
    }
  ],
  external: ['@capacitor/core']
};