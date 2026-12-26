package com.aistra.hail.ui.home

import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.aistra.hail.app.HailData.tags

class HomeAdapter(fragment: HomeFragment, private val permafrost: Boolean) : FragmentStateAdapter(fragment) {
    override fun getItemCount(): Int = if (permafrost) 1 else tags.size

    override fun createFragment(position: Int): Fragment = PagerFragment.newInstance(permafrost)

    override fun getItemId(position: Int): Long =
        if (permafrost) PERMAFROST_ITEM_ID else tags[position].second.toLong()

    override fun containsItem(itemId: Long): Boolean =
        if (permafrost) itemId == PERMAFROST_ITEM_ID else tags.any { it.second.toLong() == itemId }

    companion object {
        private const val PERMAFROST_ITEM_ID = Long.MIN_VALUE
    }
}
