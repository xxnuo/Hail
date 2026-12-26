package com.aistra.hail.ui.main

import android.text.InputFilter
import android.text.InputType
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SearchView
import androidx.core.content.getSystemService
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.aistra.hail.app.HailData

abstract class MainFragment : Fragment() {
    private class T9DigitInputFilter : InputFilter {
        override fun filter(
            source: CharSequence,
            start: Int,
            end: Int,
            dest: android.text.Spanned?,
            dstart: Int,
            dend: Int
        ): CharSequence? {
            val digits = source.subSequence(start, end).filter { it in '0'..'9' }
            return if (digits.length == end - start) null else digits
        }
    }

    protected val activity: MainActivity get() = requireActivity() as MainActivity

    private var t9Owner: View? = null
    private var t9InsetTarget: View? = null
    private var t9AppliedPadding = 0
    private var t9BackCallback: OnBackPressedCallback? = null
    private var t9BoundEditText: EditText? = null
    private var t9FocusListener: View.OnFocusChangeListener? = null
    private var t9LifecycleObserver: DefaultLifecycleObserver? = null

    protected fun setupT9EditText(
        editText: EditText,
        insetTarget: View
    ) {
        if (!HailData.nineKeySearch) {
            resetSystemInput(editText)
            return
        }
        setupT9Input(
            ownerView = editText,
            editText = editText,
            insetTarget = insetTarget,
            appendDigit = { digit ->
                editText.append(digit.toString())
            },
            backspace = { deleteLastChar(editText) },
            clearFocus = editText::clearFocus
        )
    }

    protected fun setupT9Search(
        searchView: SearchView,
        menuItem: MenuItem,
        insetTarget: View
    ) {
        val editText = searchView.findViewById<EditText>(androidx.appcompat.R.id.search_src_text)
        if (!HailData.nineKeySearch) {
            resetSystemInput(editText)
            return
        }
        val activate = setupT9Input(
            ownerView = searchView,
            editText = editText,
            insetTarget = insetTarget,
            appendDigit = { digit ->
                editText.append(digit.toString())
            },
            backspace = { deleteLastChar(editText) },
            clearFocus = searchView::clearFocus
        ) ?: return
        searchView.setOnSearchClickListener { activate() }
        searchView.setOnQueryTextFocusChangeListener { _, hasFocus ->
            if (hasFocus) activate()
        }
        searchView.setOnCloseListener {
            if (searchView.query.isNullOrEmpty()) hideT9Keyboard(searchView)
            false
        }
        menuItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                searchView.post { activate() }
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                hideT9Keyboard(searchView)
                return true
            }
        })
    }

    private fun setupT9Input(
        ownerView: View,
        editText: EditText,
        insetTarget: View,
        appendDigit: (Char) -> Unit,
        backspace: () -> Unit,
        clearFocus: () -> Unit
    ): (() -> Unit)? {
        if (!HailData.nineKeySearch) return null
        t9BackCallback?.remove()
        val backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                clearFocus()
                hideT9Keyboard(ownerView)
            }
        }
        t9BackCallback = backCallback
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
        editText.inputType = InputType.TYPE_NULL
        editText.showSoftInputOnFocus = false
        setT9DigitFilter(editText, true)

        fun activate() {
            if (!HailData.nineKeySearch || !isAdded || view == null) return
            t9Owner = ownerView
            t9InsetTarget = insetTarget
            hideSystemKeyboard(editText)
            activity.t9Keyboard.onDigitClick = { digit ->
                if (t9Owner == ownerView && view != null && viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    appendDigit(digit)
                }
            }
            activity.t9Keyboard.onBackspaceClick = {
                if (t9Owner == ownerView && view != null && viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    backspace()
                }
            }
            activity.t9Keyboard.onHideClick = {
                clearFocus()
                hideT9Keyboard(ownerView)
            }
            activity.t9Keyboard.showKeyboard()
            activity.fab.hide()
            backCallback.isEnabled = true
            applyT9PaddingAfterLayout(ownerView)
        }

        val focusListener = View.OnFocusChangeListener { _, hasFocus ->
            if (hasFocus) activate()
        }
        t9BoundEditText = editText
        t9FocusListener = focusListener
        editText.setOnClickListener { activate() }
        editText.onFocusChangeListener = focusListener
        t9LifecycleObserver?.let(viewLifecycleOwner.lifecycle::removeObserver)
        t9LifecycleObserver = object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                hideT9Keyboard(ownerView)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                hideT9Keyboard(ownerView)
                unbindT9Listeners(editText)
            }
        }.also(viewLifecycleOwner.lifecycle::addObserver)
        return ::activate
    }

    private fun unbindT9Listeners(editText: EditText) {
        if (editText.onFocusChangeListener === t9FocusListener) {
            editText.setOnClickListener(null)
            editText.onFocusChangeListener = null
        }
        if (t9BoundEditText === editText) {
            t9BoundEditText = null
            t9FocusListener = null
        }
    }

    private fun hideT9Keyboard(owner: View) {
        if (t9Owner != owner) return
        val host = getActivity() as? MainActivity
        host?.t9Keyboard?.run {
            hideKeyboard()
            onDigitClick = null
            onBackspaceClick = null
            onHideClick = null
        }
        t9BackCallback?.isEnabled = false
        applyT9Padding(0)
        t9Owner = null
        t9InsetTarget = null
        if (host?.fab?.tag == true) host.fab.show()
    }

    protected fun hideT9KeyboardFor(owner: View) {
        hideT9Keyboard(owner)
    }

    private fun applyT9PaddingAfterLayout(ownerView: View) {
        val keyboard = activity.t9Keyboard
        keyboard.doOnLayout {
            if (t9Owner == ownerView && keyboard.isVisible) {
                applyT9Padding(keyboard.height)
            }
        }
    }

    private fun applyT9Padding(keyboardHeight: Int) {
        val target = t9InsetTarget ?: return
        val basePadding = (target.paddingBottom - t9AppliedPadding).coerceAtLeast(0)
        t9AppliedPadding = keyboardHeight
        target.setPadding(target.paddingLeft, target.paddingTop, target.paddingRight, basePadding + keyboardHeight)
    }

    private fun hideSystemKeyboard(view: View) {
        view.context.getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun resetSystemInput(editText: EditText) {
        hideT9Keyboard(editText)
        t9BackCallback?.remove()
        t9BackCallback = null
        t9LifecycleObserver?.let {
            if (view != null) viewLifecycleOwner.lifecycle.removeObserver(it)
        }
        t9LifecycleObserver = null
        editText.setOnClickListener(null)
        editText.onFocusChangeListener = null
        if (t9BoundEditText === editText) {
            t9BoundEditText = null
            t9FocusListener = null
        }
        editText.inputType = InputType.TYPE_CLASS_TEXT
        editText.showSoftInputOnFocus = true
        setT9DigitFilter(editText, false)
    }

    private fun setT9DigitFilter(editText: EditText, enabled: Boolean) {
        val filters = editText.filters.filterNot { it is T9DigitInputFilter }
        editText.filters = if (enabled) (filters + T9DigitInputFilter()).toTypedArray() else filters.toTypedArray()
    }

    private fun deleteLastChar(editText: EditText) {
        val text = editText.text ?: return
        if (text.isEmpty()) return
        text.delete(text.length - 1, text.length)
        editText.setSelection(text.length)
    }
}
