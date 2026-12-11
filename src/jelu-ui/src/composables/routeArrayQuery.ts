import { useRouteQuery } from '@vueuse/router';
import { Ref } from 'vue';

/**
 * Array-valued route query (e.g. `lastEventTypes`).
 *
 * Plain `useRouteQuery(name, [])` has two problems with arrays:
 * - after it writes the query, the router hands back a new array with the same items; useRouteQuery
 *   compares by reference, sees a change and triggers watchers a second time (duplicate requests);
 * - a single value read from the URL (`?lastEventTypes=FINISHED`) arrives as a plain string, which
 *   breaks checkbox v-models that expect an array.
 * This getter always returns an array and keeps the previous array when the items are unchanged.
 */
export function useRouteArrayQuery<T extends string>(name: string): Ref<Array<T>> {
  let last: Array<T> = []
  const get = (value: unknown): Array<T> => {
    let items: Array<T>
    if (value == null) {
      items = []
    } else if (Array.isArray(value)) {
      items = value as Array<T>
    } else {
      items = [value as T]
    }
    if (items.length === last.length && items.every((item, index) => item === last[index])) {
      return last
    }
    last = items
    return items
  }
  return useRouteQuery(name, [] as Array<T>, { transform: { get } }) as unknown as Ref<Array<T>>
}
