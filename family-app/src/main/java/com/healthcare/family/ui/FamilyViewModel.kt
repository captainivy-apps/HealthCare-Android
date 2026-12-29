package com.healthcare.family.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.healthcare.core.network.ApiException
import com.healthcare.core.network.BindingDto
import com.healthcare.family.FamilyApp
import com.healthcare.family.data.ElderData
import com.healthcare.family.sync.FamilySyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class FamilyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as FamilyApp).repository

    private val _bindings = MutableStateFlow<List<BindingDto>>(emptyList())
    val bindings: StateFlow<List<BindingDto>> = _bindings
    private val _elders = MutableStateFlow<Map<String, ElderData>>(emptyMap())
    val elders: StateFlow<Map<String, ElderData>> = _elders
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _detailLoading = MutableStateFlow(false)
    val detailLoading: StateFlow<Boolean> = _detailLoading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast

    init {
        // Show cached data immediately, then refresh.
        val cached = repo.cachedBindings()
        _bindings.value = cached
        _elders.value = cached.filter { it.status == "active" }.mapNotNull { b -> repo.cachedElder(b.counterpartId)?.let { b.counterpartId to it } }.toMap()
        refreshHome()
        FamilySyncScheduler.schedulePeriodic(app)
    }

    private fun friendly(e: Throwable): String = when (e) {
        is ApiException -> e.message
        is IOException -> "网络不可用，已显示上次同步的数据"
        else -> e.message ?: "操作失败"
    }

    fun consumeToast() { _toast.value = null }

    fun refreshHome() {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            try {
                val list = withContext(Dispatchers.IO) { repo.getBindings() }
                _bindings.value = list
                val current = _elders.value.toMutableMap()
                for (b in list.filter { it.status == "active" }) {
                    val d = runCatching { withContext(Dispatchers.IO) { repo.refreshElder(b.counterpartId) } }.getOrNull()
                        ?: repo.cachedElder(b.counterpartId)
                    if (d != null) current[b.counterpartId] = d
                }
                _elders.value = current
            } catch (e: Throwable) {
                _error.value = friendly(e)
            } finally {
                _loading.value = false
            }
        }
    }

    fun refreshElder(elderId: String) {
        viewModelScope.launch {
            _detailLoading.value = true
            try {
                val d = withContext(Dispatchers.IO) { repo.refreshElder(elderId) }
                _elders.value = _elders.value + (elderId to d)
            } catch (e: Throwable) {
                val cached = repo.cachedElder(elderId)
                if (cached != null) _elders.value = _elders.value + (elderId to cached)
                if (e is ApiException && e.httpStatus == 403) {
                    repo.evictElder(elderId)
                    _elders.value = _elders.value - elderId
                    _toast.value = "长辈已解除绑定或关闭了共享"
                    refreshHome()
                } else {
                    _toast.value = friendly(e)
                }
            } finally {
                _detailLoading.value = false
            }
        }
    }

    fun bind(baseUrl: String, code: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { repo.bind(baseUrl, code) }
                val msg = if (res.status == "pending") "已提交绑定，请长辈在手机上点击“允许”" else "绑定成功"
                FamilySyncScheduler.syncNow(getApplication())
                refreshHome()
                withContext(Dispatchers.Main) { onResult(true, msg) }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { onResult(false, friendly(e)) }
            }
        }
    }

    fun unbind(binding: BindingDto, onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.revoke(binding.id, binding.counterpartId) }
                _bindings.value = _bindings.value.filter { it.id != binding.id }
                _elders.value = _elders.value - binding.counterpartId
                _toast.value = "已解除绑定，本地数据已清除"
                withContext(Dispatchers.Main) { onDone() }
            } catch (e: Throwable) {
                _toast.value = friendly(e)
            }
        }
    }

    fun refreshFromHome() {
        FamilySyncScheduler.syncNow(getApplication())
        refreshHome()
    }

    companion object {
        fun factory(app: Application) = viewModelFactory {
            initializer { FamilyViewModel(app) }
        }
    }
}
