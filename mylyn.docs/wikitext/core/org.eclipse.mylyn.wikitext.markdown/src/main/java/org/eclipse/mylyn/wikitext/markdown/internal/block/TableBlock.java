/*******************************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.mylyn.wikitext.markdown.internal.block;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.eclipse.mylyn.wikitext.markdown.internal.util.LookAheadReader;
import org.eclipse.mylyn.wikitext.markdown.internal.util.ReadAheadBlock;
import org.eclipse.mylyn.wikitext.parser.Attributes;
import org.eclipse.mylyn.wikitext.parser.DocumentBuilder.BlockType;

/**
 * A block that parses GitHub Flavored Markdown (GFM) pipe tables. It starts on a line containing a pipe that is followed by a delimiter row
 * (e.g., <code>|---|---|</code>).
 */
public class TableBlock extends NestableBlock implements ReadAheadBlock {

	private static final Pattern DELIMITER_ROW_PATTERN = Pattern.compile(
			"^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?$"); //$NON-NLS-1$

	private int blockLineCount = 0;

	private int headerCellCount = 0;

	@Override
	public boolean canStart(String line, int lineOffset, LookAheadReader lookAheadReader) {
		blockLineCount = 0;
		if (lineOffset != 0 || line.indexOf('|') == -1) {
			return false;
		}
		String nextLine = lookAheadReader.lookAhead();
		// Require at least one pipe to distinguish from a thematic break or an underlined heading.
		return nextLine != null && nextLine.indexOf('|') != -1
				&& DELIMITER_ROW_PATTERN.matcher(nextLine.trim()).matches();
	}

	@Override
	public boolean canStart(String line, int lineOffset) {
		String message = "Read-ahead required, call canStart(String, int, LookAheadReader) instead."; //$NON-NLS-1$
		throw new UnsupportedOperationException(message);
	}

	@Override
	protected int processLineContent(String line, int offset) {
		if (blockLineCount == 0) {
			emitTableStart(line);
		} else if (blockLineCount > 1) {
			// Per GFM: a table row is any line containing a pipe. A line without a pipe ends the table.
			if (line.indexOf('|') == -1) {
				setClosed(true);
				return 0;
			}
			emitDataRow(line);
		}
		blockLineCount++;
		return -1;
	}

	private void emitTableStart(String headerLine) {
		builder.beginBlock(BlockType.TABLE, new Attributes());
		// Emit header row
		builder.beginBlock(BlockType.TABLE_ROW, new Attributes());
		List<Integer> cellOffsets = new ArrayList<>();
		String[] headerCells = parseCells(headerLine, cellOffsets);
		headerCellCount = headerCells.length;
		for (int i = 0; i < headerCells.length; i++) {
			builder.beginBlock(BlockType.TABLE_CELL_HEADER, new Attributes());
			markupLanguage.emitMarkupLine(getParser(), state, cellOffsets.get(i), headerCells[i].trim(), 0);
			builder.endBlock(); // table cell
		}
		builder.endBlock(); // table row
	}

	private void emitDataRow(String line) {
		builder.beginBlock(BlockType.TABLE_ROW, new Attributes());
		List<Integer> cellOffsets = new ArrayList<>();
		String[] cells = parseCells(line, cellOffsets);
		for (int i = 0; i < headerCellCount; i++) {
			String cell = i < cells.length ? cells[i] : ""; //$NON-NLS-1$
			builder.beginBlock(BlockType.TABLE_CELL_NORMAL, new Attributes());
			int offset = i < cells.length ? cellOffsets.get(i) : 0;
			markupLanguage.emitMarkupLine(getParser(), state, offset, cell.trim(), 0);
			builder.endBlock(); // table cell
		}
		builder.endBlock(); // table row
	}

	private static int skipSpaces(String line, int from, int end) {
		// Same test as String.trim(), which strips the cell text.
		while (from < end && line.charAt(from) <= ' ') {
			from++;
		}
		return from;
	}

	private String[] parseCells(String line, List<Integer> cellOffsets) {
		// Cell offsets point to the first non-space character, relative to line.
		int end = line.length();
		while (end > 0 && line.charAt(end - 1) <= ' ') { // as String.trim()
			end--;
		}
		int start = skipSpaces(line, 0, end);
		if (start < end && line.charAt(start) == '|') {
			start = skipSpaces(line, start + 1, end);
		}
		if (end > start && line.charAt(end - 1) == '|') {
			end--;
		}

		List<String> cells = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean escaped = false;
		int cellStart = start;
		for (int i = start; i < end; i++) {
			char c = line.charAt(i);
			if (escaped) {
				if (c != '|') {
					// Preserve non-pipe escapes so downstream inline parsing can handle them.
					current.append('\\');
				}
				current.append(c);
				escaped = false;
			} else if (c == '\\') {
				escaped = true;
			} else if (c == '|') {
				cells.add(current.toString());
				cellOffsets.add(cellStart);
				current.setLength(0);
				cellStart = skipSpaces(line, i + 1, end);
			} else {
				current.append(c);
			}
		}
		if (escaped) {
			current.append('\\');
		}
		cells.add(current.toString());
		cellOffsets.add(cellStart);
		return cells.toArray(new String[0]);
	}

	@Override
	public void setClosed(boolean closed) {
		if (closed && !isClosed()) {
			builder.endBlock(); // table
		}
		super.setClosed(closed);
	}
}
