import { screen } from './shared.js';

const MENU = 'sieve-screen';

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.create({ id: MENU, title: 'Screen “%s” with Sieve', contexts: ['selection'] });
});

chrome.contextMenus.onClicked.addListener((info, tab) => {
  if (info.menuItemId === MENU) screen(info.selectionText, { index: tab ? tab.index + 1 : undefined });
});

// Alt+Shift+S: the selection on the current page
chrome.commands.onCommand.addListener(async (command, tab) => {
  if (command !== 'screen-selection' || !tab?.id) return;
  try {
    const [r] = await chrome.scripting.executeScript({ target: { tabId: tab.id }, func: () => String(getSelection()) });
    if (r?.result) screen(r.result, { index: tab.index + 1 });
  } catch {
    // Pages the browser keeps extensions out of (its own pages, the web store)
  }
});

// Address bar: type "sieve", a space and a name
chrome.omnibox.setDefaultSuggestion({ description: 'Screen “%s” against the sanctions lists with Sieve' });
chrome.omnibox.onInputEntered.addListener(text => screen(text, { window: false }));
