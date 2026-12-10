// @splidejs/vue-splide ships its TypeScript sources instead of declaration files ("types": "src/js/index.ts"),
// so vue-tsc type-checks them and fails under our strict settings. tsconfig "paths" points the type
// resolution here; the runtime import (Vite) still uses the package's dist build.
import { DefineComponent, Plugin } from 'vue'

export const Splide: DefineComponent<{ options?: Record<string, unknown> }>
export const SplideSlide: DefineComponent
declare const VueSplide: Plugin
export default VueSplide
