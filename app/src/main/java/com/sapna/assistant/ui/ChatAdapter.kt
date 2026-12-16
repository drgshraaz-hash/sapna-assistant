package com.sapna.assistant.ui

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.sapna.assistant.R
import com.sapna.assistant.core.ChatMessage
import com.sapna.assistant.databinding.ItemChatBinding

/** Renders chat history as user / assistant bubbles. */
class ChatAdapter : RecyclerView.Adapter<ChatAdapter.VH>() {

    private val items = ArrayList<ChatMessage>()

    fun setItems(list: List<ChatMessage>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun add(message: ChatMessage) {
        items.add(message)
        notifyItemInserted(items.size - 1)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemChatBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    class VH(private val binding: ItemChatBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(msg: ChatMessage) {
            val ctx = binding.root.context
            val isUser = msg.role == "user"
            binding.bubble.text = msg.text
            binding.bubble.background = ContextCompat.getDrawable(
                ctx, if (isUser) R.drawable.bg_chat_bubble_user else R.drawable.bg_chat_bubble_ai
            )
            binding.row.gravity = if (isUser) Gravity.END else Gravity.START
        }
    }
}
