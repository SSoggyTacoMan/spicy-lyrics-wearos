package com.tx24.spicyplayer.wear.anim

import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bloom's motion is worked out from the song's position alone. These tests pin the two things
 * that make it read like the phone: one edge sweeping a row, and a line dimming after it is sung.
 */
class BloomAnimatorTest {
    private fun word(startMs: Long, endMs: Long) = AnimSpan(startMs, endMs)

    private fun line(
        row: Int,
        startMs: Long,
        endMs: Long,
        vararg words: AnimSpan,
    ): AnimLine {
        val each = 100f
        return AnimLine(
            row = row,
            startMs = startMs,
            endMs = endMs,
            words = words.toList(),
            geometry = words.mapIndexed { index, _ ->
                AnimWordGeometry(
                    x = index * each,
                    width = each,
                    row = 0,
                    rowStart = index == 0,
                    rowEnd = index == words.lastIndex,
                    letters = 5,
                )
            },
        )
    }

    private fun step(
        animator: WearAnimator,
        rows: List<AnimLine>,
        position: Long,
        motion: Motion = Motion.Full,
    ) = animator.step(rows, position, 0.016f, motion, AnimStyle.Bloom, textPx = 40f)[0]

    @Test fun `one edge sweeps a row from left to right`() {
        val rows = listOf(line(0, 0, 4_000, word(0, 2_000), word(2_000, 4_000)))
        val animator = WearAnimator()
        val early = step(animator, rows, 800)
        assertTrue("first word has started: ${early.words[0].fill}", early.words[0].fill in -50f..99f)
        assertEquals(-50f, early.words[1].fill, 0.01f)

        val later = step(animator, rows, 3_200)
        assertEquals(100f, later.words[0].fill, 0.01f)
        assertTrue("second word is being crossed: ${later.words[1].fill}", later.words[1].fill in -50f..99f)
    }

    @Test fun `a word lifts as it starts and stays up when it is sung`() {
        val rows = listOf(line(0, 0, 4_000, word(0, 2_000)))
        val animator = WearAnimator()
        val started = step(animator, rows, 100).words[0]
        assertTrue("started lift ${started.lift}", started.lift < 0f)
        val sung = step(animator, rows, 3_000).words[0]
        assertTrue("sung lift ${sung.lift}", sung.lift < -0.04f)
    }

    @Test fun `a finished line dims after its moment`() {
        val rows = listOf(line(0, 0, 2_000, word(0, 2_000)))
        val animator = WearAnimator()
        assertEquals(1f, step(animator, rows, 1_000).opacity, 0.01f)
        val dim = step(animator, rows, 3_500).opacity
        assertTrue("dimmed to $dim", dim < 0.4f)
    }

    @Test fun `motion off lights the word whole, with no scale or lift`() {
        val rows = listOf(line(0, 0, 4_000, word(0, 2_000)))
        val animator = WearAnimator()
        val pose = step(animator, rows, 1_000, Motion.None).words[0]
        assertEquals(1f, pose.scale, 0f)
        assertEquals(0f, pose.lift, 0f)
        assertEquals(0f, pose.glow, 0f)
        // No sweep: lit whole from its first moment, not part-way through.
        assertEquals(100f, pose.fill, 0f)
        val unsung = step(animator, listOf(line(0, 5_000, 8_000, word(5_000, 6_000))), 1_000, Motion.None).words[0]
        assertEquals(-50f, unsung.fill, 0f)
    }

    @Test fun `notes between lines fade in and then close away`() {
        val dots = AnimLine(
            row = 0,
            startMs = 10_000,
            endMs = 15_000,
            dots = listOf(word(10_000, 11_000), word(11_000, 12_000), word(12_000, 13_000)),
        )
        val animator = WearAnimator()
        val early = animator.step(listOf(dots), 10_500, 0.016f, Motion.Full, AnimStyle.Bloom, 40f)[0]
        assertTrue("a dot is lit", early.dots.any { it.lit > 0.1f })
        assertTrue("group is open", early.scale > 0.5f)
        val after = animator.step(listOf(dots), 16_000, 0.016f, Motion.Full, AnimStyle.Bloom, 40f)[0]
        assertTrue("dots have gone: ${after.opacity}", after.opacity < 0.05f)
    }

    @Test fun `a line far from the song carries no word poses`() {
        val rows = (0..10).map { index ->
            line(index, index * 1_000L, index * 1_000L + 900L, word(index * 1_000L, index * 1_000L + 900L))
        }
        val poses = WearAnimator().step(rows, 5_100, 0.016f, Motion.Full, AnimStyle.Bloom, 40f)
        assertTrue("the song's own line has words", poses[5].words.isNotEmpty())
        assertTrue("a far line has none", poses[0].words.isEmpty())
    }

    @Test fun `bloom runs the lyrics a breath behind the song's clock`() {
        val rows = listOf(line(0, 0, 4_000, word(1_000, 3_000)))
        val animator = WearAnimator()
        // 10 ms into the word is still before it starts, once the shift is taken off.
        val before = step(animator, rows, 1_010)
        assertEquals(-50f, before.words[0].fill, 0.01f)
        assertEquals(0f, before.words[0].lift, 0.01f)
        // 50 ms in, the shifted position (16.5 ms) is inside the word and it lifts.
        val inside = step(animator, rows, 1_050)
        assertTrue("lift ${inside.words[0].lift}", inside.words[0].lift < 0f)
        // Spring reads the clock straight: 10 ms in is already sung.
        val spring = animator.step(rows, 1_010, 0.016f, Motion.Full, AnimStyle.Spring, 40f)[0]
        assertTrue("spring fill ${spring.words[0].fill}", spring.words[0].fill > -20f)
    }

    @Test fun `a line-synced line lights whole, with no glow, and tones up and down as a whole`() {
        val rows = listOf(AnimLine(row = 0, startMs = 0, endMs = 4_000, lineTimed = true))
        val animator = WearAnimator()
        val sung = step(animator, rows, 2_000)
        assertEquals(100f, sung.fill, 0.01f)
        assertEquals(0f, sung.glow, 0.01f)
        assertEquals(1f, sung.opacity, 0.01f)
        // Lighting up takes its own moment, quicker than the dimming down after.
        val lighting = step(animator, rows, 100).opacity
        assertTrue("lighting opacity $lighting", lighting > 0.34f && lighting < 1f)
        val dimming = step(animator, rows, 4_100).opacity
        assertTrue("dimming opacity $dimming", dimming > 0.34f && dimming < 1f)
        val dimmed = step(animator, rows, 4_500).opacity
        assertEquals(0.34f, dimmed, 0.02f)
        val ahead = step(animator, rows, -1_000)
        assertEquals(-50f, ahead.fill, 0.01f)
        assertTrue("rest opacity ${ahead.opacity}", ahead.opacity <= 0.34f)
    }

    @Test fun `the dots fade with the group as the break closes`() {
        val dots = AnimLine(
            row = 0,
            startMs = 10_000,
            endMs = 15_000,
            dots = listOf(word(10_000, 11_000), word(11_000, 12_000), word(12_000, 13_000)),
        )
        val animator = WearAnimator()
        val mid = animator.step(listOf(dots), 12_500, 0.016f, Motion.Full, AnimStyle.Bloom, 40f)[0]
        val midLit = mid.dots.maxOf { it.lit }
        assertEquals(0.94f, midLit, 0.02f)
        // Half a second before the line ends the group is on its way out.
        val late = animator.step(listOf(dots), 14_600, 0.016f, Motion.Full, AnimStyle.Bloom, 40f)[0]
        val lateLit = late.dots.maxOf { it.lit }
        assertTrue("fading: mid $midLit, late $lateLit", lateLit < midLit && lateLit > 0.05f)
    }

    @Test fun `a word sung in syllables fills at its letters' own pace`() {
        // "wo…": "w" 0–1000 then "o…" 1000–4000, each letter 75 px of the 150 px word.
        val letterSpans = listOf(listOf(AnimSpan(0, 1_000), AnimSpan(1_000, 4_000)))
        val geometry = listOf(
            AnimWordGeometry(
                x = 0f, width = 150f, row = 0, rowStart = true, rowEnd = true, letters = 5,
                letterX = floatArrayOf(0f, 75f), letterW = floatArrayOf(75f, 75f),
            ),
        )
        val plainGeometry = listOf(
            AnimWordGeometry(x = 0f, width = 150f, row = 0, rowStart = true, rowEnd = true, letters = 5),
        )
        val withLetters = listOf(AnimLine(0, 0, 4_000, listOf(word(0, 4_000)), letters = letterSpans, geometry = geometry))
        val plain = listOf(AnimLine(0, 0, 4_000, listOf(word(0, 4_000)), geometry = plainGeometry))
        val animator = WearAnimator()
        // At 2 s the word is half over by its own time, but the first letter is done and the long
        // second one only a third through, so the paced edge runs well ahead of the even one.
        val paced = step(animator, withLetters, 2_000).words[0].fill
        val even = step(animator, plain, 2_000).words[0].fill
        assertTrue("paced $paced should run ahead of even $even", paced > even + 15f)
    }

    @Test fun `paced share follows each letter's own time`() {
        val starts = longArrayOf(0, 1_000, 2_600)
        val ends = longArrayOf(1_000, 2_600, 4_000)
        val x = floatArrayOf(0f, 50f, 100f)
        val w = floatArrayOf(50f, 50f, 50f)
        // Halfway through "w": a third of the word's width.
        assertEquals(25.0 / 150.0, BloomMotion.pacedShare(starts, ends, x, w, 500.0)!!, 1e-6)
        // "w" done, "o" 5/8 through: 50 + 50·5/8 of 150.
        assertEquals((50.0 + 50.0 * 0.625) / 150.0, BloomMotion.pacedShare(starts, ends, x, w, 2_000.0)!!, 1e-6)
        assertEquals(1.0, BloomMotion.pacedShare(starts, ends, x, w, 9_000.0)!!, 1e-6)
        assertEquals(0.0, BloomMotion.pacedShare(starts, ends, x, w, -5.0)!!, 1e-6)
        assertEquals(null, BloomMotion.pacedShare(longArrayOf(0), ends, x, w, 0.0))
    }

    @Test fun `a held word swells letter by letter, pushing its neighbours apart`() {
        // "wo…": "w" 0–1000 then "o…" 1000–4000, each letter 75 px of the 150 px word.
        val rows = listOf(
            AnimLine(
                0, 0, 4_000, listOf(word(0, 4_000)),
                letters = listOf(listOf(AnimSpan(0, 1_000), AnimSpan(1_000, 4_000))),
                geometry = listOf(
                    AnimWordGeometry(
                        x = 0f, width = 150f, row = 0, rowStart = true, rowEnd = true, letters = 5,
                        letterX = floatArrayOf(0f, 75f), letterW = floatArrayOf(75f, 75f),
                    ),
                ),
            ),
        )
        val animator = WearAnimator()
        val pose = step(animator, rows, 500).words[0]
        assertEquals(2, pose.letters.size)
        // The first letter has been swelling longer, so it is bigger; the push parts them.
        assertTrue("scales ${pose.letters[0].scale} vs ${pose.letters[1].scale}", pose.letters[0].scale > pose.letters[1].scale)
        assertTrue("push ${pose.letters[0].xEm} / ${pose.letters[1].xEm}", pose.letters[0].xEm < 0f && pose.letters[1].xEm > 0f)
        // The fill follows the syllables: the first letter is further lit than the second.
        assertTrue("fills ${pose.letters[0].fill} vs ${pose.letters[1].fill}", pose.letters[0].fill > pose.letters[1].fill)
        // The word itself stays put; its letters carry the swell.
        assertEquals(1f, pose.scale, 0.001f)
        assertEquals(0f, pose.lift, 0.001f)
        // Once sung, the letters are done and the word draws whole again.
        val sung = step(animator, rows, 4_500).words[0]
        assertTrue("letters gone when sung: ${sung.letters.size}", sung.letters.isEmpty())
        assertEquals(100f, sung.fill, 0.01f)
    }

    @Test fun `the edge is where the sweep math puts it`() {
        // A word 100px wide, one second long: at half its time the fade's middle has crossed.
        val edge = BloomMotion.sweepEdges(
            arrayOf(BloomMotion.Span(0f, 100f, 0.5f, rowStart = true, rowEnd = true)),
            longArrayOf(0),
            longArrayOf(2_000),
            fade = 40f,
            t = 1_000.0,
        )[0]
        val fill = BloomMotion.gradientPosition(edge, 0f, 100f, 40f)
        assertTrue("fill $fill", fill in 0f..40f)
    }
}
