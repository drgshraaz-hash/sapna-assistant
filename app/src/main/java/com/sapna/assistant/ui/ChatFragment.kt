package com.sapna.assistant.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.sapna.assistant.core.ChatMessage
import com.sapna.assistant.core.SapnaApp
import com.sapna.assistant.databinding.FragmentChatBinding
import com.sapna.assistant.voice.SapnaEngine
import kotlinx.coroutines.launch

/** Chat tab: typed conversation with history persisted to the local database. */
class ChatFragment : Fragment() {

    private var _binding: FragmentChatBinding? = null
    private val binding get() = _binding!!

    private val adapter = ChatAdapter()

    private val replyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val text = intent?.getStringExtra(SapnaEngine.EXTRA_TEXT).orEmpty()
            if (text.isNotBlank()) {
                adapter.add(ChatMessage(role = "assistant", text = text))
                scrollToBottom()
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _binding = FragmentChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.recycler.layoutManager = LinearLayoutManager(requireContext())
        binding.recycler.adapter = adapter
        adapter.setItems(SapnaApp.instance.db.recentMessages(200))
        scrollToBottom()

        binding.sendButton.setOnClickListener { send() }
    }

    private fun send() {
        val text = binding.input.text.toString().trim()
        if (text.isEmpty()) return
        binding.input.setText("")
        adapter.add(ChatMessage(role = "user", text = text))
        scrollToBottom()
        lifecycleScope.launch {
            runCatching { SapnaEngine.process(requireContext(), text, speak = true) }
        }
    }

    private fun scrollToBottom() {
        binding.recycler.post {
            val count = adapter.itemCount
            if (count > 0) binding.recycler.scrollToPosition(count - 1)
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            requireContext(), replyReceiver,
            IntentFilter(SapnaEngine.ACTION_REPLY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onPause() {
        super.onPause()
        runCatching { requireContext().unregisterReceiver(replyReceiver) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
