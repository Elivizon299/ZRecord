/* Prefix lookup used by the upstream LSPlant tests (revision 3a24063).
 * Include xDL's implementation so the lookup uses the same symbol table data. */
#include "xdl.c"

void *zsound_art_symbol_prefix(void *handle, const char *prefix) {
    if (handle == NULL || prefix == NULL) return NULL;
    xdl_t *image = handle;
    xdl_ensure_symtab_loaded(image);
    if (image->symtab == NULL) return NULL;
    for (size_t i = 0; i < image->symtab_cnt; ++i) {
        ElfW(Sym) *symbol = image->symtab + i;
        if (!XDL_SYMTAB_IS_EXPORT_SYM(symbol->st_shndx) || symbol->st_name >= image->strtab_sz)
            continue;
        if (xdl_util_starts_with(image->strtab + symbol->st_name, prefix))
            return xdl_resolve_symbol_address(image, symbol, NULL);
    }
    return NULL;
}
