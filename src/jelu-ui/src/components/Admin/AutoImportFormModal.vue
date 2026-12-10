<script setup lang="ts">
import { useOruga } from "@oruga-ui/oruga-next";
import { ComputedRef, Ref, computed, reactive, ref } from "vue";
import { useI18n } from 'vue-i18n';
import { useStore } from 'vuex';
import { useLocalStorage } from '@vueuse/core';
import { Book, UserBook } from "../../model/Book";
import { LibraryFilter } from "../../model/LibraryFilter";
import { Metadata } from "../../model/Metadata";
import { PluginInfo } from "../../model/PluginInfo";
import { ServerSettings } from "../../model/ServerSettings";
import { bookService } from "../../services/bookService";
import { userBookService } from "../../services/userBookService";
import { metadataService } from "../../services/metadataService";
import { key } from '../../store';
import { ObjectUtils } from "../../utils/ObjectUtils";
import { StringUtils } from "../../utils/StringUtils";
import MetadataDetail from '../Metadata/MetadataDetail.vue';
import MetadataPluginsModal from '../Metadata/MetadataPluginsModal.vue';
import ScanModal from '../Book/ScanModal.vue';
import EditBookModal from '../Book/EditBookModal.vue';
import MergeBookModal from '../Book/MergeBookModal.vue';
import SearchResultsModal from '../Search/SearchResultsModal.vue';
import useTypography from "../../composables/typography";
import { useRouter } from 'vue-router';

const { t } = useI18n({
      inheritLocale: true,
      useScope: 'global'
    })
const store = useStore(key)

const oruga = useOruga();
const router = useRouter();

const props = defineProps<{
  book?: Book | UserBook,
  hideBarcodeAndManual?: boolean,
}>()

const getBookData = (b: Book | UserBook | undefined): Book | undefined => {
  if (!b) return undefined
  if ('book' in b) return (b as UserBook).book as Book
  return b as Book
}

const bookData = computed(() => getBookData(props.book))

const form = reactive({
  title: bookData.value?.title || '',
  isbn: bookData.value?.isbn13 || bookData.value?.isbn10 || '',
  authors: bookData.value?.authors?.map((a: any) => a.name).join(', ') || '',
})

const serverSettings: ComputedRef<ServerSettings> = computed(() => {
  return store != undefined && store.getters.getSettings
})

const emit = defineEmits(['close', 'metadataReceived']);

const metadata: Ref<Metadata|null> = ref(null)

const errorMessage = ref("");

const displayForm: Ref<boolean> = ref(true)

const progress: Ref<boolean> = ref(false)

const plugins: Ref<PluginInfo[]> = ref([])

const storedLanguage = useLocalStorage("jelu_language", "en")

const localResults: Ref<Book[]> = ref([])
const showLocalResults = ref(false)
const isBlocked = ref(false)

const storedSearchResults: Ref<Metadata[]> = ref([])
const storedSearchPlugins: Ref<PluginInfo[]> = ref([])
const selectedSearchIndex = ref<number | undefined>(undefined)
const showSearch = ref(false)
const searchLoading = ref(false)

const fetchMetadata = async () => {
  progress.value = true
  try {
    const searchPlugins = plugins.value.length > 0
      ? plugins.value
      : serverSettings.value?.metadataPlugins || []

    const results = await metadataService.searchMetadataWithPlugins({
      isbn: form.isbn,
      title: form.title,
      authors: form.authors,
      plugins: searchPlugins,
      language: storedLanguage.value
    })

    storedSearchResults.value = results || []
    storedSearchPlugins.value = searchPlugins
    searchLoading.value = false
    showSearch.value = true
  } catch (error) {
    console.error('Search failed', error)
    ObjectUtils.toast(oruga, "info", 'Suche fehlgeschlagen')
  } finally {
    progress.value = false
  }
}

const handleSearchResultSelect = async (result: Book | Metadata) => {
  // Show loading spinner on selected book
  searchLoading.value = true
  
  // Store selected index for scroll restoration on re-open
  if (!('id' in result)) {
    const meta = result as Metadata
    selectedSearchIndex.value = storedSearchResults.value.findIndex(
      r => r.title === meta.title && r.goodreadsId === meta.goodreadsId
    )
  }
  
  // Prepare metadata to pass to EditBookModal
  let metadataToSend: Metadata
  
  // Check if it's a Book (has id) or Metadata (no id)
  if ('id' in result) {
    // It's a Book from local DB - convert to Metadata format
    const bookResult = result as Book
    metadataToSend = {
      title: bookResult.title,
      authors: bookResult.authors?.map(a => a.name) || [],
      translators: bookResult.translators?.map(a => a.name) || [],
      isbn13: bookResult.isbn13,
      isbn10: bookResult.isbn10,
      publisher: bookResult.publisher,
      publishedDate: bookResult.publishedDate ?? undefined,
      pageCount: bookResult.pageCount ?? undefined,
      language: bookResult.language,
      summary: bookResult.summary,
      image: bookResult.image ?? undefined,
      tags: bookResult.tags?.map(t => t.name) || [],
      series: bookResult.series?.[0]?.name,
      numberInSeries: bookResult.series?.[0]?.numberInSeries ?? undefined,
      googleId: bookResult.googleId,
      amazonId: bookResult.amazonId,
      goodreadsId: bookResult.goodreadsId,
      librarythingId: bookResult.librarythingId,
      isfdbId: bookResult.isfdbId,
      openlibraryId: bookResult.openlibraryId,
      noosfereId: bookResult.noosfereId,
      inventaireId: bookResult.inventaireId,
    }
  } else {
    // It's Metadata from external provider
    metadataToSend = result as Metadata
    
    // Check if Goodreads is activated in settings
    const goodreadsActive = serverSettings.value?.metadataPlugins?.some(
      p => p.name === 'goodreads'
    )
    
    // Lazy load full metadata from Goodreads
    if (goodreadsActive && metadataToSend.goodreadsId) {
      try {
        progress.value = true
        const fullMetadata = await metadataService.fetchMetadataWithPlugins({
          goodreadsId: metadataToSend.goodreadsId,
          plugins: [{ name: 'goodreads', order: 0 }]
        })
        if (fullMetadata && fullMetadata.title) {
          // Validate: check that lazy loaded title matches the search result
          const origTitle = metadataToSend.title?.toLowerCase()?.trim()
          const fetchedTitle = fullMetadata.title?.toLowerCase()?.trim()
          const titlesMatch = origTitle && fetchedTitle && (
            origTitle.includes(fetchedTitle) || fetchedTitle.includes(origTitle)
          )
          if (titlesMatch) {
            metadataToSend = fullMetadata
          } else {
            console.warn('Goodreads edition mismatch, keeping original',
              { expected: metadataToSend.title, got: fullMetadata.title })
          }
        }
      } catch (e) {
        console.error('Failed to lazy load Goodreads metadata', e)
      } finally {
        progress.value = false
      }
    }
    
    // Fallback: try to fetch via ISBN if search result has no ISBN
    if (!metadataToSend.isbn13 && !metadataToSend.isbn10 && metadataToSend.title) {
      try {
        const isbn = metadataToSend.isbn13 || metadataToSend.isbn10
        if (!isbn) {
          // Build plugins list from active providers (skip Goodreads if already tried)
          const activePlugins = serverSettings.value?.metadataPlugins
            ?.filter(p => p.name !== 'goodreads')
            ?.map(p => ({ name: p.name, order: p.order })) || []
          if (activePlugins.length > 0) {
            progress.value = true
            const fallbackMetadata = await metadataService.fetchMetadataWithPlugins({
              title: metadataToSend.title,
              authors: metadataToSend.authors?.join(', '),
              plugins: activePlugins
            })
            if (fallbackMetadata && fallbackMetadata.title) {
              // Merge: keep existing fields, fill in missing
              metadataToSend = { ...fallbackMetadata, ...metadataToSend }
            }
          }
        }
      } catch (e) {
        console.error('Failed to fetch fallback metadata', e)
      } finally {
        progress.value = false
      }
    }
  }
  
  // Close SearchResultsModal, open edit modal
  showSearch.value = false
  searchLoading.value = false
  
  // Check if there's an existing book (was passed as prop)
  const existingBook = bookData.value
  if (props.book && existingBook) {
    // Open MergeBookModal with existing book and fetched metadata
    oruga.modal.open({
      component: MergeBookModal,
      trapFocus: true,
      active: true,
      cancelable: ['outside'],
      scroll: 'clip',
      props: {
        book: existingBook,
        metadata: metadataToSend
      },
      onClose: (mergedData: any) => {
        // Transfer merged data back to form - only update non-empty fields
        if (mergedData) {
          if (mergedData.title) form.title = mergedData.title
          if (mergedData.authors?.length) form.authors = mergedData.authors.join(', ')
          if (mergedData.isbn13) form.isbn = mergedData.isbn13
          else if (mergedData.isbn10) form.isbn = mergedData.isbn10
        }
        // Close AutoImportFormModal after MergeBookModal closes
        emit('close')
      }
    })
  } else {
    // No existing book - open EditBookModal directly with new metadata
    oruga.modal.open({
      component: EditBookModal,
      trapFocus: true,
      active: true,
      cancelable: ['outside'],
      scroll: 'clip',
      props: {
        book: metadataToSend
      },
      onClose: (reason: any) => {
        // If user cancelled (didn't save), re-open search results
        if (reason === 'cancel' && storedSearchResults.value.length > 0) {
          searchLoading.value = false
          showSearch.value = true
        } else {
          emit('close')
        }
      }
    })
  }
}

const discard = () => {
    displayForm.value = true
    metadata.value = null
  }

const searchLocally = async () => {
  const queryParts: string[] = []
  // Search by title and author ONLY (without ISBN)
  if (form.title) queryParts.push(form.title)
  if (form.authors) queryParts.push(form.authors)
  
  if (queryParts.length > 0) {
    const response = await bookService.findBooks(
      queryParts.join(' '), 
      0, // page
      10, // size - show top 10
      undefined, 
      LibraryFilter.ANY // Search ALL books, not just user's
    )
    localResults.value = response.content
    if (localResults.value.length > 0) {
      showLocalResults.value = true
      isBlocked.value = true // BLOCK external search
    }
  }
}

const importData = () => {
    emit('metadataReceived', metadata.value)
    emit('close')
  }

const addToLibraryAndNavigate = async (bookId: string) => {
  try {
    // Get book as UserBook (creates entry if not exists)
    const userBook = await userBookService.getBookAsUserBook(bookId)
    
    // Check if already in user's library (has UserBook entry)
    if (userBook != null && userBook.id != null) {
      ObjectUtils.toast(oruga, "info", 'Buch ist bereits in Ihrer Bibliothek')
      emit('close')
      router.push({ name: 'book-detail', params: { bookId: userBook.id } })
      return
    }
    
    // Convert UserBook to Metadata format for pre-filling AddBook.vue
    const metadata: Metadata = {
      title: userBook.book.title,
      authors: userBook.book.authors?.map(a => a.name) || [],
      translators: userBook.book.translators?.map(a => a.name) || [],
      isbn13: userBook.book.isbn13 ?? undefined,
      isbn10: userBook.book.isbn10 ?? undefined,
      publisher: userBook.book.publisher,
      publishedDate: userBook.book.publishedDate ?? undefined,
      pageCount: userBook.book.pageCount ?? undefined,
      language: userBook.book.language,
      summary: userBook.book.summary,
      image: userBook.book.image ?? undefined,
      tags: userBook.book.tags?.map(t => t.name) || [],
      series: userBook.book.series?.[0]?.name,
      numberInSeries: userBook.book.series?.[0]?.numberInSeries ?? undefined,
    }
    
    // Emit metadataReceived event to pre-fill AddBook.vue
    emit('metadataReceived', metadata)
    emit('close')
    
    // Navigate to add-book page (form will be pre-filled)
    router.push({ name: 'add-book' })
  } catch (error: any) {
    console.error('Failed to add book to library', error)
    if (error.response?.status === 404) {
      ObjectUtils.toast(oruga, "danger", 'Buch nicht in Datenbank gefunden (nur im Suchindex?)')
    } else {
      ObjectUtils.toast(oruga, "danger", 'Fehler beim Hinzufügen zur Bibliothek')
    }
  }
}

const isValid = computed(() => StringUtils.isNotBlank(form.title)
|| StringUtils.isNotBlank(form.isbn)
|| StringUtils.isNotBlank(form.authors))

const formattedErrorMessage = computed(() => {
  return metadata.value?.pluginErrorMessage?.replace(/\n/g, '<br>') || ''
})

let barcodeReader: any = null

function toggleScanModal() {
    oruga.modal.open({
      component: ScanModal,
      trapFocus: true,
      active: true,
      cancelable: ['outside'],
      scroll: 'keep',
      props: {
      },
      events: {
        decoded: async (barcode: string|null) => {
          if (barcode != null) {
            // First search locally by ISBN
            try {
              const response = await bookService.findBooks(barcode, 0, 1, undefined, LibraryFilter.ANY)
              if (response.content.length > 0) {
                // Found locally - convert to Metadata and pass to EditBookModal
                const book = response.content[0]
                const metadata: Metadata = {
                  title: book.title,
                  authors: book.authors?.map(a => a.name) || [],
                  translators: book.translators?.map(a => a.name) || [],
                  isbn13: book.isbn13,
                  isbn10: book.isbn10,
                  publisher: book.publisher,
                  publishedDate: book.publishedDate ?? undefined,
                  pageCount: book.pageCount ?? undefined,
                  language: book.language,
                  summary: book.summary,
                  image: book.image ?? undefined,
                  tags: book.tags?.map(t => t.name) || [],
                  series: book.series?.[0]?.name,
                  numberInSeries: book.series?.[0]?.numberInSeries ?? undefined,
                  googleId: book.googleId,
                  amazonId: book.amazonId,
                  goodreadsId: book.goodreadsId,
                  librarythingId: book.librarythingId,
                  isfdbId: book.isfdbId,
                  openlibraryId: book.openlibraryId,
                  noosfereId: book.noosfereId,
                  inventaireId: book.inventaireId,
                }
                oruga.modal.open({
                  component: EditBookModal,
                  trapFocus: true,
                  active: true,
                  cancelable: ['outside'],
                  scroll: 'clip',
                  props: {
                    book: metadata
                  },
                  onClose: () => {
                    emit('close')
                  }
                })
                return
              }
            } catch (e) {
              console.error('Local search failed', e)
            }
            
            // Not found locally - try external search using searchMetadataWithPlugins (better for scan)
            progress.value = true
            try {
              console.log('Scanning barcode:', barcode)
              const plugins = serverSettings.value?.metadataPlugins || []
              console.log('Using plugins:', plugins)
              // ISBN search: use fetchMetadataWithPlugins (single result) for ISBN lookup
              const metadata = await metadataService.fetchMetadataWithPlugins({
                isbn: barcode,
                title: '',
                authors: '',
                plugins: plugins,
                language: storedLanguage.value
              })
if (metadata && metadata.title) {
                oruga.modal.open({
                  component: EditBookModal,
                  trapFocus: true,
                  active: true,
                  cancelable: ['outside'],
                  scroll: 'clip',
                  props: {
                    book: metadata
                  },
                  onClose: () => {
                    emit('close')
                  }
                })
                return
              } else {
                console.log('No metadata found for barcode:', barcode)
                ObjectUtils.toast(oruga, "info", 'Keine Metadaten für diesen Barcode gefunden')
              }
            } catch (e) {
              console.error('External search failed', e)
              ObjectUtils.toast(oruga, "danger", 'Suche fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)))
            } finally {
              progress.value = false
            }
          }
        },
        barcodeLoaded: (reader: any) => {
          barcodeReader = reader
        }
      },
      onClose: scanModalClosed
    });
}

function scanModalClosed() {
}

function togglePluginsModal() {
    oruga.modal.open({
      component: MetadataPluginsModal,
      trapFocus: true,
      active: true,
      cancelable: ['outside'],
      scroll: 'keep',
      props: { },
      events: {
        plugins: (received: Array<PluginInfo>) => { plugins.value = received }
      },
      onClose: pluginsModalClosed
    });
}

function pluginsModalClosed() {
}

const openEmptyEditBook = () => {
  const emptyMetadata: Metadata = {
    title: '',
    authors: [],
    translators: [],
    isbn13: '',
    isbn10: '',
    publisher: '',
    publishedDate: '',
    pageCount: 0,
    language: '',
    summary: '',
    image: '',
    tags: [],
    series: '',
    numberInSeries: 0,
  }
  oruga.modal.open({
    component: EditBookModal,
    trapFocus: true,
    active: true,
    cancelable: ['outside'],
    scroll: 'clip',
    props: {
      book: emptyMetadata
    },
    onClose: (args: any) => {
      if (args && args[0] === 'save') {
        emit('close')
      }
    }
  })
}

const { typographyClasses } = useTypography()
</script>

<template>
  <section class="jl-modal" style="--modal-width: min(676px, calc(100vw - 24px)); --modal-min-height: 12rem;">
    <!-- Header -->
    <div class="flex justify-between items-center mb-5">
      <h2 class="text-lg font-semibold" :class="typographyClasses">
        {{ t('labels.import_book') }}
      </h2>
      <div class="flex gap-2">
        <button
          class="btn btn-ghost btn-sm"
          @click="togglePluginsModal"
          :title="t('labels.choose_plugins')"
        >
          <svg
            xmlns="http://www.w3.org/2000/svg"
            class="h-5 w-5"
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
          >
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M10.325 4.317c.426-1.756 2.924-1.756 3.35 0a1.724 1.724 0 002.573 1.066c1.543-.94 3.31.826 2.37 2.37a1.724 1.724 0 001.065 2.572c1.756.426 1.756 2.924 0 3.35a1.724 1.724 0 00-1.066 2.573c.94 1.543-.826 3.31-2.37 2.37a1.724 1.724 0 00-2.572 1.065c-.426 1.756-2.924 1.756-3.35 0a1.724 1.724 0 00-2.573-1.066c-1.543.94-3.31-.826-2.37-2.37a1.724 1.724 0 00-1.065-2.572c-1.756-.426-1.756-2.924 0-3.35a1.724 1.724 0 001.066-2.573c-.94-1.543.826-3.31 2.37-2.37.996.608 2.296.07 2.572-1.065z" />
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 12a3 3 0 11-6 0 3 3 0 016 0z" />
          </svg>
        </button>
        <button @click="emit('close')" class="btn btn-sm btn-circle btn-outline ml-auto">
        <i class="mdi mdi-close mdi-18px"></i>
      </button>
      </div>
    </div>

    <!-- SUCHE Section -->
    <div class="mb-4">
      <div class="text-xs font-semibold uppercase opacity-60 tracking-wider mb-1 px-1">Suche</div>
      <div class="bg-base-100 rounded-xl border border-base-300 overflow-hidden">
        <!-- Titel -->
        <div class="flex items-center gap-3 px-4 py-3 border-b border-base-200">
          <label class="text-sm font-medium w-14 shrink-0">Titel</label>
          <input
            v-model="form.title"
            placeholder="Titel oder Stichwort"
            class="flex-1 bg-transparent outline-none text-sm"
            @keyup.enter="fetchMetadata"
          >
        </div>
        <!-- Autor -->
        <div class="flex items-center gap-3 px-4 py-3 border-b border-base-200">
          <label class="text-sm font-medium w-14 shrink-0">Autor</label>
          <input
            v-model="form.authors"
            placeholder="Name des Autors"
            class="flex-1 bg-transparent outline-none text-sm"
            @keyup.enter="fetchMetadata"
          >
        </div>
        <!-- ISBN -->
        <div class="flex items-center gap-3 px-4 py-3 border-b border-base-200">
          <label class="text-sm font-medium w-14 shrink-0">ISBN</label>
          <input
            v-model="form.isbn"
            placeholder="13-stellige Nummer"
            class="flex-1 bg-transparent outline-none text-sm"
            @keyup.enter="fetchMetadata"
          >
        </div>
        <!-- Suche starten Button -->
        <button
          @click="fetchMetadata"
          :disabled="!isValid || progress"
          class="w-full py-3 font-medium text-center transition-colors"
          :class="progress ? 'text-base-content/60 cursor-wait' : 'text-error hover:bg-base-200'"
        >
          <span v-if="progress" class="loading loading-spinner loading-sm mr-2"></span>
          <span>Suche starten</span>
        </button>
      </div>
      <p v-if="errorMessage" class="text-error text-sm mt-1 px-1">{{ errorMessage }}</p>
    </div>

    <!-- BARCODE Section -->
    <div v-if="!props.hideBarcodeAndManual" class="mb-4">
      <div class="text-xs font-semibold uppercase opacity-60 tracking-wider mb-1 px-1">Barcode</div>
      <div class="bg-base-100 rounded-xl border border-base-300 overflow-hidden">
        <button
          @click="toggleScanModal"
          class="w-full py-3 text-error font-medium text-center hover:bg-base-200 transition-colors"
        >
          Barcode einscannen
        </button>
      </div>
    </div>

    <!-- MANUELL ERFASSEN Section -->
    <div v-if="!props.hideBarcodeAndManual" class="mb-4">
      <div class="text-xs font-semibold uppercase opacity-60 tracking-wider mb-1 px-1">Manuell erfassen</div>
      <div class="bg-base-100 rounded-xl border border-base-300 overflow-hidden">
        <button
          @click="openEmptyEditBook"
          class="w-full py-3 text-error font-medium text-center hover:bg-base-200 transition-colors"
        >
          Buch manuell erfassen
        </button>
      </div>
    </div>
  </section>

  <!-- Inline search results modal (reactive loading prop) -->
  <o-modal :active="showSearch" @close="showSearch = false" :cancelable="['escape', 'outside']">
    <SearchResultsModal
      :results="storedSearchResults"
      :loading="searchLoading"
      :scroll-on-open-index="selectedSearchIndex"
      @select="handleSearchResultSelect"
      @close="showSearch = false"
    />
  </o-modal>
</template>

<style lang="scss">

</style>
