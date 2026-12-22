package app.znote.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.znote.data.BlockDetail
import app.znote.data.NoteStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.znote.data.detail

/**
 * 条目详情的状态持有者 —— **ViewModel + StateFlow + IO 调度**
 * （`SPEC-ui.md` §5 第 16 项：现状是 UI 线程同步查询）。
 *
 * ## 为什么是 ViewModel 而不是 `remember`
 *
 * ① **IO 不在组合期**：`store.detail(id)` 走 `Dispatchers.IO`，主线程不阻塞
 *    （详情页 < 200ms 的硬指标，`SPEC-editor.md` E15）。
 * ② **配置变化不重查**：ViewModel 活过旋转；`remember` 会被丢弃 → 旋转一次就重查一次。
 * ③ **作用域正确**：在 NavHost destination 内取到的 `LocalViewModelStoreOwner` 是
 *    **NavBackStackEntry** → 详情页的 VM 随 entry 生死，不会泄漏到别的屏。
 */
class BlockDetailViewModel(private val store: NoteStore) : ViewModel() {

    private val _state = MutableStateFlow<BlockDetailUiState>(BlockDetailUiState.Loading)
    val state: StateFlow<BlockDetailUiState> = _state.asStateFlow()

    /** 当前加载的块 —— 用来去重，避免同块重复查。 */
    private var loadedId: String? = null

    /** 加载（或重新加载）一个块。 */
    fun load(blockId: String, force: Boolean = false) {
        if (!force && loadedId == blockId) return
        loadedId = blockId
        viewModelScope.launch {
            _state.value = BlockDetailUiState.Loading
            val detail = withContext(Dispatchers.IO) { store.detail(blockId) }
            _state.value =
                if (detail == null) BlockDetailUiState.Missing else BlockDetailUiState.Ready(detail)
        }
    }

    /** 数据被本屏改动后重新拉取。 */
    fun refresh() {
        loadedId?.let { load(it, force = true) }
    }
}

/**
 * 详情页状态 —— 覆盖 `SPEC-screens.md` §5 的四态（正常 / 空 / 加载 / 错误）。
 */
sealed interface BlockDetailUiState {
    /** 加载中（`SPEC-editor.md` E15：详情页打开 < 200ms，通常一闪而过）。 */
    data object Loading : BlockDetailUiState

    /** 条目已被删除（状态矩阵：S05 错误态「条目已被删除」）。 */
    data object Missing : BlockDetailUiState

    /** 正常。 */
    data class Ready(val detail: BlockDetail) : BlockDetailUiState
}
