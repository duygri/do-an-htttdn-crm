import {defineConfig,loadEnv} from 'vite';
export default defineConfig(({mode})=>{
  const env=loadEnv(mode,process.cwd(),'VITE_');
  const target=env.VITE_BACKEND_URL || 'http://localhost:8080';
  return {server:{proxy:{'/api':target,'/healthz':target}}};
});
