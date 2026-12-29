// Invoked by ParityCheck only in the separate fixture APK. Each phase uses a fresh process.
(async function check(phase) {
  const find = selector => document.querySelector(selector);
  const content = () => find("#screen").textContent;
  const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
  async function wait(test, description) {
    const end = Date.now() + 8000;
    while (!test()) {
      if (Date.now() > end) throw new Error("Expected " + description + " on " + location.hash);
      await delay(70);
    }
  }
  async function click(selector) {
    await wait(() => find(selector) && !find(selector).disabled, selector);
    find(selector).click();
    await delay(100);
  }
  async function choose(index, model) {
    const picker = 'select[data-picker="' + index + '"]';
    await wait(() => find(picker), picker);
    const list = find(picker);
    const option = [...list.options].find(item => item.text.includes(model));
    if (!option) throw new Error("Missing option " + model);
    list.value = option.value;
    list.dispatchEvent(new Event("change", { bubbles: true }));
    await delay(100);
  }
  async function library() {
    await click('#tabs a[href="#saved"]');
    await click('a[href="#downloads"]');
    await wait(() => find(".file-row [data-pdf]") && content().includes("FX100"), "saved manual");
  }
  async function product() {
    await click('#tabs a[href="#products"]');
    await click('a[href="#product/p101"]');
    await wait(() => find("[data-download]") && find("[data-pdf]"), "brochure actions");
  }

  try {
    await wait(() => content().includes("FX200"), "expanded catalog");
    if (phase === "save") {
      await click("[data-compare]");
      await choose(0, "FX100");
      await choose(1, "FX200");
      const row = title => [...document.querySelectorAll(".measure")].find(
        el => el.querySelector("h2")?.textContent.toLowerCase().includes(title));
      await wait(() => row("battery") && row("fork length") &&
        !content().includes("Updating specifications"), "two detail responses");
      // Each cell starts with the hidden accessibility label for its model.
      const pair = title => [...row(title).querySelectorAll(".pair > div")].map(el => el.lastChild.textContent.trim());
      if (pair("capacity").join("|") !== "1.0T|2.0T" || !row("capacity").matches(".different") ||
          pair("battery").join("|") !== "24V|24V" || row("battery").matches(".different") ||
          pair("load cent").join("|") !== "600 mm|600 mm" ||
          pair("lifting height").join("|") !== "200 mm|210 mm" ||
          pair("fork length").join("|") !== "1150 mm|—") throw new Error("Incorrect comparison rows");
      const color = title => getComputedStyle(row(title).querySelector(".pair > div")).color;
      if (color("capacity") === color("battery")) throw new Error("Differences are not highlighted");
      console.info("PASS: different, equal and missing specification values");
      await choose(0, "RT200");
      await wait(() => find(".selectors").textContent.includes("RT200") &&
        location.hash.startsWith("#compare/") && !location.hash.includes("p101"), "updated comparison address");
      await click(".selectors a[data-product]");
      await wait(() => location.hash.startsWith("#product/"), "comparison detail link");
      await click(".back");
      await wait(() => find('[data-picker="0"]')?.selectedOptions[0].textContent === "RT200",
        "selected model on return from detail");
      console.info("PASS: comparison selection and back navigation");
      await product();
      await click("[data-download]");
      await wait(() => /\d+ KB/.test(find('a.available[href="#downloads"]')?.textContent), "offline PDF size");
      await library();
    } else {
      await wait(() => find("[data-retry]") && content().includes("FX200"), "cached catalog with Retry");
      if (phase === "read") {
        await click('#tabs a[href="#company"]');
        await click('a[href="#privacy"]');
        await wait(() => content().includes("Data on your Android device") &&
          content().includes("keep server logs"), "offline privacy policy");
        await click('#tabs a[href="#company"]');
        await click('a[href="#support"]');
        await wait(() => content().includes("Compare two models") &&
          content().includes("Contact our team"), "offline support");
        console.info("PASS: offline catalog fallback, privacy and support");
        await library();
        await click(".file-row [data-pdf]");
      } else {
        await library();
        await click(".file-row [data-remove]");
        await click("[data-cancel]");
        await click(".file-row [data-remove]");
        await click("[data-confirm]");
        await wait(() => !find(".file-row") && content().includes("0 PDFs"), "empty library");
        await product();
        await click("[data-download]");
        await wait(() => content().includes("Retry download"), "download failure");
        await click("[data-download]");
        await wait(() => content().includes("Retry download") && !find("a.available"), "retry feedback");
        console.info("PASS: cancel removal, confirm removal and retry unavailable PDF");
      }
    }
    console.info("DONE: " + phase);
  } catch (error) {
    console.error("FAIL: " + error.message + " / " + content().slice(0, 500).replace(/\s+/g, " "));
  }
})
